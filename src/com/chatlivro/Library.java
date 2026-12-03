package com.chatlivro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/** Persists books: an index (library.json) plus one folder per book with its text, toc and cover. */
final class Library {
    private static ArrayList<Book> books;

    static File dir(Context c, String id) {
        return new File(c.getFilesDir(), "books/" + id);
    }

    private static File index(Context c) {
        return new File(c.getFilesDir(), "library.json");
    }

    private static void ensure(Context c) {
        if (books != null) return;
        books = new ArrayList<Book>();
        try {
            JSONArray a = new JSONArray(readFile(index(c)));
            for (int i = 0; i < a.length(); i++) books.add(Book.from(a.getJSONObject(i)));
        } catch (Exception ignored) {
        }
    }

    static synchronized ArrayList<Book> all(Context c) {
        ensure(c);
        ArrayList<Book> out = new ArrayList<Book>(books);
        Collections.sort(out, new Comparator<Book>() {
            @Override
            public int compare(Book a, Book b) {
                long x = Math.max(a.lastRead, a.added), y = Math.max(b.lastRead, b.added);
                return x == y ? 0 : (x > y ? -1 : 1);
            }
        });
        return out;
    }

    static synchronized Book get(Context c, String id) {
        ensure(c);
        for (Book b : books) if (b.id.equals(id)) return b;
        return null;
    }

    static synchronized void save(Context c) {
        ensure(c);
        try {
            JSONArray a = new JSONArray();
            for (Book b : books) a.put(b.toJson());
            File tmp = new File(c.getFilesDir(), "library.json.tmp");
            writeFile(tmp, a.toString());
            tmp.renameTo(index(c));
        } catch (Exception ignored) {
        }
    }

    static Book importEpub(Context c, File epub, String fallbackTitle) throws Exception {
        EpubParser.Result r = EpubParser.parse(epub);
        if (r.items.isEmpty()) throw new IOException("O livro não tem texto legível");
        Book b = new Book();
        b.id = Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36);
        b.title = r.title;
        if ((b.title.isEmpty() || b.title.equals(epub.getName().replaceAll("(?i)\\.epub$", ""))) && fallbackTitle != null)
            b.title = fallbackTitle;
        b.author = r.author;
        b.lang = r.lang;
        b.count = r.items.size();
        b.words = r.words;
        b.added = System.currentTimeMillis();
        File d = dir(c, b.id);
        d.mkdirs();

        BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(new File(d, "text.txt")), "UTF-8"));
        try {
            for (String it : r.items) {
                w.write(it.replace('\n', '\u0003').replace('\r', ' '));
                w.write('\n');
            }
        } finally {
            w.close();
        }
        JSONArray toc = new JSONArray();
        for (int i = 0; i < r.tocIndex.size(); i++) {
            JSONObject o = new JSONObject();
            o.put("t", r.tocLabels.get(i));
            o.put("i", r.tocIndex.get(i));
            toc.put(o);
        }
        writeFile(new File(d, "toc.json"), toc.toString());

        if (r.cover != null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(r.cover, 0, r.cover.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 320 && o.outHeight / (sample * 2) >= 320) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeByteArray(r.cover, 0, r.cover.length, o);
            if (bm != null) {
                FileOutputStream out = new FileOutputStream(new File(d, "cover.jpg"));
                bm.compress(Bitmap.CompressFormat.JPEG, 88, out);
                out.close();
                b.hasCover = true;
            }
        }
        synchronized (Library.class) {
            ensure(c);
            books.add(b);
        }
        save(c);
        return b;
    }

    static void delete(Context c, Book b) {
        synchronized (Library.class) {
            ensure(c);
            books.remove(b);
        }
        save(c);
        File d = dir(c, b.id);
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        d.delete();
    }

    static String[] loadItems(Context c, String id) throws IOException {
        ArrayList<String> out = new ArrayList<String>();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(new File(dir(c, id), "text.txt")), "UTF-8"));
        try {
            String l;
            while ((l = r.readLine()) != null) if (l.length() > 1) out.add(l.replace('\u0003', '\n'));
        } finally {
            r.close();
        }
        return out.toArray(new String[0]);
    }

    static JSONArray loadToc(Context c, String id) {
        try {
            return new JSONArray(readFile(new File(dir(c, id), "toc.json")));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static String readFile(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    static void writeFile(File f, String s) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(s.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }
}

final class Book {
    String id, title = "", author = "", lang = "", preview = "";
    int count, pos, words;
    long added, lastRead;
    boolean hasCover;

    JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id).put("title", title).put("author", author).put("lang", lang).put("preview", preview)
                .put("count", count).put("pos", pos).put("words", words).put("added", added)
                .put("lastRead", lastRead).put("cover", hasCover);
        return o;
    }

    static Book from(JSONObject o) {
        Book b = new Book();
        b.id = o.optString("id");
        b.title = o.optString("title");
        b.author = o.optString("author");
        b.lang = o.optString("lang");
        b.preview = o.optString("preview");
        b.count = o.optInt("count");
        b.pos = o.optInt("pos");
        b.words = o.optInt("words");
        b.added = o.optLong("added");
        b.lastRead = o.optLong("lastRead");
        b.hasCover = o.optBoolean("cover");
        return b;
    }

    int percent() {
        return count == 0 ? 0 : (int) (pos * 100L / count);
    }
}
