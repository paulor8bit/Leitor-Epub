package com.chatlivro;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/** Paragraphs the reader marked as favourite or wrote an opinion about, across all books. */
final class Notes {
    static final class Note {
        String book, text, note = "";
        int idx;
        boolean fav;
        long time;

        boolean empty() {
            return !fav && (note == null || note.trim().isEmpty());
        }
    }

    private static ArrayList<Note> cache;

    private static File file(Context c) {
        return new File(c.getFilesDir(), "notes.json");
    }

    private static synchronized ArrayList<Note> load(Context c) {
        if (cache != null) return cache;
        cache = new ArrayList<Note>();
        try {
            File f = file(c);
            if (f.exists()) {
                JSONArray a = new JSONArray(Library.readFile(f));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Note n = new Note();
                    n.book = o.getString("book");
                    n.idx = o.getInt("idx");
                    n.text = o.optString("text");
                    n.note = o.optString("note");
                    n.fav = o.optBoolean("fav");
                    n.time = o.optLong("time");
                    cache.add(n);
                }
            }
        } catch (Exception ignored) {
        }
        return cache;
    }

    private static void save(Context c) {
        try {
            JSONArray a = new JSONArray();
            for (Note n : cache)
                a.put(new JSONObject().put("book", n.book).put("idx", n.idx).put("text", n.text)
                        .put("note", n.note).put("fav", n.fav).put("time", n.time));
            Library.writeFile(file(c), a.toString());
        } catch (Exception ignored) {
        }
    }

    static synchronized Note get(Context c, String book, int idx) {
        for (Note n : load(c)) if (n.book.equals(book) && n.idx == idx) return n;
        return null;
    }

    /** Creates, updates or (when nothing is left) removes the note for one paragraph. */
    static synchronized void put(Context c, String book, int idx, String text, boolean fav, String note) {
        Note n = get(c, book, idx);
        if (n == null) {
            n = new Note();
            n.book = book;
            n.idx = idx;
            load(c).add(n);
        }
        n.text = text;
        n.fav = fav;
        n.note = note == null ? "" : note.trim();
        n.time = System.currentTimeMillis();
        if (n.empty()) cache.remove(n);
        save(c);
    }

    static synchronized void remove(Context c, Note n) {
        load(c).remove(n);
        save(c);
    }

    static synchronized void removeBook(Context c, String book) {
        ArrayList<Note> keep = new ArrayList<Note>();
        for (Note n : load(c)) if (!n.book.equals(book)) keep.add(n);
        cache = keep;
        save(c);
    }

    /** Newest first. */
    static synchronized ArrayList<Note> all(Context c) {
        ArrayList<Note> r = new ArrayList<Note>(load(c));
        Collections.sort(r, new Comparator<Note>() {
            public int compare(Note a, Note b) {
                return Long.compare(b.time, a.time);
            }
        });
        return r;
    }
}
