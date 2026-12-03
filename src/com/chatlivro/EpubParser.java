package com.chatlivro;

import android.text.Html;
import android.text.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads an EPUB (zip + OPF + XHTML) into a flat list of headings and paragraphs. */
final class EpubParser {

    static final class Result {
        String title = "", author = "", lang = "";
        /** Each item: first char 'H' (heading) or 'P' (paragraph), then the text. */
        final ArrayList<String> items = new ArrayList<String>();
        final ArrayList<String> tocLabels = new ArrayList<String>();
        final ArrayList<Integer> tocIndex = new ArrayList<Integer>();
        byte[] cover;
        int words;
    }

    private static final Pattern FULL_PATH = Pattern.compile("full-path\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern ITEM = Pattern.compile("<(?:\\w+:)?item\\s[^>]*>");
    private static final Pattern ITEMREF = Pattern.compile("<(?:\\w+:)?itemref\\s[^>]*>");
    private static final Pattern META = Pattern.compile("<(?:\\w+:)?meta\\s[^>]*>");
    private static final Pattern ENCODING = Pattern.compile("encoding\\s*=\\s*[\"']([\\w.-]+)[\"']");
    private static final Pattern DROP = Pattern.compile("(?is)<(script|style|head|svg)\\b.*?</\\1\\s*>|<!--.*?-->");
    private static final Pattern WS = Pattern.compile("\\s+");
    private static final Pattern HEAD_OPEN = Pattern.compile("(?i)<h[1-3]\\b[^>]*>");
    private static final Pattern BR = Pattern.compile("(?i)<br\\b[^>]*>");
    private static final Pattern BLOCK = Pattern.compile("(?i)</?(p|div|h[1-6]|li|ul|ol|blockquote|tr|table|section|article|header|footer|aside|figure|figcaption|dd|dt|dl|pre|hr|nav|title|body)\\b[^>]*>");
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern ENTITY = Pattern.compile("&(#[xX][0-9a-fA-F]+|#[0-9]+|[a-zA-Z][a-zA-Z0-9]*);");
    private static final Pattern SPACES = Pattern.compile("[ \\t\\u00A0\\u2000-\\u200B\\u202F\\u3000]+");
    private static final HashMap<String, String> NAMED = new HashMap<String, String>();

    static {
        String[] e = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ",
                "mdash", "\u2014", "ndash", "\u2013", "hellip", "\u2026", "lsquo", "\u2018", "rsquo", "\u2019",
                "ldquo", "\u201C", "rdquo", "\u201D", "laquo", "\u00AB", "raquo", "\u00BB", "shy", "",
                "middot", "\u00B7", "bull", "\u2022", "copy", "\u00A9", "deg", "\u00B0", "zwj", "", "zwnj", ""};
        for (int i = 0; i < e.length; i += 2) NAMED.put(e[i], e[i + 1]);
    }

    static Result parse(File file) throws IOException {
        ZipFile zip = new ZipFile(file);
        try {
            HashMap<String, ZipEntry> lower = new HashMap<String, ZipEntry>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                lower.put(e.getName().toLowerCase(Locale.ROOT), e);
            }
            Result r = new Result();
            String opfPath = null;
            String container = readText(zip, lower, "META-INF/container.xml");
            if (container != null) {
                Matcher m = FULL_PATH.matcher(container);
                if (m.find()) opfPath = m.group(1);
            }
            if (opfPath == null || find(zip, lower, opfPath) == null) {
                opfPath = null;
                for (String n : lower.keySet())
                    if (n.endsWith(".opf")) {
                        opfPath = lower.get(n).getName();
                        break;
                    }
            }
            if (opfPath == null) throw new IOException("Arquivo EPUB inválido (OPF ausente)");
            String opf = readText(zip, lower, opfPath);
            if (opf == null) throw new IOException("OPF ilegível");
            int slash = opfPath.lastIndexOf('/');
            String base = slash >= 0 ? opfPath.substring(0, slash + 1) : "";

            r.title = oneLine(decode(stripTags(tagText(opf, "title"))));
            r.author = oneLine(decode(stripTags(tagText(opf, "creator"))));
            r.lang = oneLine(tagText(opf, "language"));

            HashMap<String, String> href = new HashMap<String, String>();
            HashMap<String, String> type = new HashMap<String, String>();
            ArrayList<String> order = new ArrayList<String>();
            String coverHref = null;
            Matcher im = ITEM.matcher(opf);
            while (im.find()) {
                String tag = im.group();
                String id = attr(tag, "id"), h = attr(tag, "href"), mt = attr(tag, "media-type"), props = attr(tag, "properties");
                if (id == null || h == null) continue;
                href.put(id, h);
                type.put(id, mt == null ? "" : mt.toLowerCase(Locale.ROOT));
                order.add(id);
                if (props != null && props.contains("cover-image")) coverHref = h;
            }
            if (coverHref == null) {
                Matcher mm = META.matcher(opf);
                while (mm.find()) {
                    String tag = mm.group();
                    if ("cover".equals(attr(tag, "name"))) {
                        String cid = attr(tag, "content");
                        if (cid != null && href.containsKey(cid) && type.get(cid).startsWith("image")) coverHref = href.get(cid);
                        break;
                    }
                }
            }
            if (coverHref == null) {
                for (String id : order) {
                    if (type.get(id).startsWith("image") && (id.toLowerCase(Locale.ROOT).contains("cover")
                            || href.get(id).toLowerCase(Locale.ROOT).contains("cover"))) {
                        coverHref = href.get(id);
                        break;
                    }
                }
            }
            if (coverHref != null) r.cover = readBytes(zip, lower, resolve(base, coverHref));

            ArrayList<String> spine = new ArrayList<String>();
            Matcher sm = ITEMREF.matcher(opf);
            while (sm.find()) {
                String tag = sm.group();
                String id = attr(tag, "idref");
                if (id != null && href.containsKey(id) && !"no".equals(attr(tag, "linear"))) spine.add(href.get(id));
            }
            if (spine.isEmpty()) {
                for (String id : order) if (type.get(id).contains("html")) spine.add(href.get(id));
            }

            int part = 0;
            for (String h : spine) {
                String html = readText(zip, lower, resolve(base, h));
                if (html == null) continue;
                int before = r.items.size();
                int tocBefore = r.tocIndex.size();
                extract(html, r);
                if (r.items.size() > before) {
                    part++;
                    if (r.tocIndex.size() == tocBefore) {
                        r.tocLabels.add("Parte " + part);
                        r.tocIndex.add(before);
                    }
                }
            }
            if (r.title.isEmpty()) r.title = file.getName().replaceAll("(?i)\\.epub$", "");
            return r;
        } finally {
            zip.close();
        }
    }

    private static void extract(String html, Result r) {
        String s = html;
        int b = indexOfIgnoreCase(s, "<body");
        if (b >= 0) s = s.substring(b);
        s = DROP.matcher(s).replaceAll(" ");
        s = WS.matcher(s).replaceAll(" ");
        s = HEAD_OPEN.matcher(s).replaceAll("\n\u0002");
        s = BR.matcher(s).replaceAll("\u0003");
        s = BLOCK.matcher(s).replaceAll("\n");
        s = TAG.matcher(s).replaceAll("");
        String[] parts = s.split("\n");
        for (String part : parts) {
            boolean head = part.indexOf('\u0002') >= 0;
            part = decode(part.replace("\u0002", ""));
            part = SPACES.matcher(part).replaceAll(" ");
            String[] lines = part.split("\u0003");
            StringBuilder sb = new StringBuilder();
            for (String l : lines) {
                l = l.trim();
                if (l.isEmpty()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(l);
            }
            if (sb.length() == 0) continue;
            String text = sb.toString();
            if (head && text.length() <= 160) {
                String label = text.replace('\n', ' ');
                r.tocLabels.add(label);
                r.tocIndex.add(r.items.size());
                r.items.add("H" + label);
            } else {
                r.items.add("P" + text);
                r.words += countWords(text);
            }
        }
    }

    static int countWords(String t) {
        int n = 0;
        boolean in = false;
        for (int i = 0; i < t.length(); i++) {
            boolean w = !Character.isWhitespace(t.charAt(i));
            if (w && !in) n++;
            in = w;
        }
        return n;
    }

    private static String decode(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        Matcher m = ENTITY.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String e = m.group(1), rep;
            try {
                if (e.startsWith("#x") || e.startsWith("#X")) rep = new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
                else if (e.startsWith("#")) rep = new String(Character.toChars(Integer.parseInt(e.substring(1))));
                else {
                    rep = NAMED.get(e);
                    if (rep == null) {
                        rep = Html.fromHtml("&" + e + ";").toString();
                        NAMED.put(e, rep);
                    }
                }
            } catch (Exception ex) {
                rep = "";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String stripTags(String s) {
        return s == null ? "" : TAG.matcher(s).replaceAll("");
    }

    private static String oneLine(String s) {
        return s == null ? "" : WS.matcher(s).replaceAll(" ").trim();
    }

    private static String tagText(String xml, String local) {
        Matcher m = Pattern.compile("(?is)<(?:\\w+:)?" + local + "\\b[^>]*>(.*?)</(?:\\w+:)?" + local + "\\s*>").matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("(?:^|\\s)" + Pattern.quote(name) + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").matcher(tag);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    private static int indexOfIgnoreCase(String s, String what) {
        int n = what.length();
        for (int i = 0; i + n <= s.length(); i++) if (s.regionMatches(true, i, what, 0, n)) return i;
        return -1;
    }

    static String resolve(String base, String href) {
        int hash = href.indexOf('#');
        if (hash >= 0) href = href.substring(0, hash);
        try {
            href = URLDecoder.decode(href.replace("+", "%2B"), "UTF-8");
        } catch (Exception ignored) {
        }
        String full = href.startsWith("/") ? href.substring(1) : base + href;
        ArrayList<String> out = new ArrayList<String>();
        for (String seg : full.split("/")) {
            if (seg.equals("..")) {
                if (!out.isEmpty()) out.remove(out.size() - 1);
            } else if (!seg.isEmpty() && !seg.equals(".")) out.add(seg);
        }
        return TextUtils.join("/", out);
    }

    private static ZipEntry find(ZipFile z, HashMap<String, ZipEntry> lower, String path) {
        ZipEntry e = z.getEntry(path);
        if (e == null) e = lower.get(path.toLowerCase(Locale.ROOT));
        return e;
    }

    private static byte[] readBytes(ZipFile z, HashMap<String, ZipEntry> lower, String path) throws IOException {
        ZipEntry e = find(z, lower, path);
        if (e == null) return null;
        InputStream in = z.getInputStream(e);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readText(ZipFile z, HashMap<String, ZipEntry> lower, String path) throws IOException {
        byte[] b = readBytes(z, lower, path);
        if (b == null) return null;
        String head = new String(b, 0, Math.min(b.length, 300), Charset.forName("ISO-8859-1"));
        String cs = "UTF-8";
        Matcher m = ENCODING.matcher(head);
        if (m.find()) cs = m.group(1);
        int off = 0;
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) off = 3;
        try {
            return new String(b, off, b.length - off, Charset.forName(cs));
        } catch (Exception ex) {
            return new String(b, off, b.length - off, Charset.forName("UTF-8"));
        }
    }
}
