package com.chatlivro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;

/** A chat with every favourite paragraph and every opinion the reader wrote, grouped by book. */
public class NotesActivity extends Activity {
    private LinearLayout content;
    private TextView subtitle;

    @Override
    protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        Ui.bars(this, Ui.HEADER);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(this);
        header.setBackgroundColor(Ui.HEADER);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(4), 0, Ui.dp(12), 0);
        ImageView back = Ui.iconButton(this, Icon.BACK, Ui.TEXT, 0, 11);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        ImageView av = new ImageView(this);
        av.setImageDrawable(new Icon(Icon.STAR, Ui.ON_ACCENT));
        av.setBackground(Ui.oval(Ui.ACCENT));
        av.setPadding(Ui.dp(9), Ui.dp(9), Ui.dp(9), Ui.dp(9));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40));
        alp.setMargins(Ui.dp(4), 0, Ui.dp(12), 0);
        header.addView(av, alp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, 17, Ui.TEXT, true);
        title.setText("Favoritos e opiniões");
        texts.addView(title);
        subtitle = Ui.text(this, 13, Ui.SUB, false);
        texts.addView(subtitle);
        header.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header, new LinearLayout.LayoutParams(-1, Ui.dp(62)));

        ScrollView sv = new ScrollView(this);
        sv.setBackground(Ui.wallpaper());
        sv.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, Ui.dp(8), 0, Ui.dp(24));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        content.removeAllViews();
        ArrayList<Notes.Note> all = Notes.all(this);
        int favs = 0, ops = 0;
        for (Notes.Note n : all) {
            if (n.fav) favs++;
            if (!n.note.isEmpty()) ops++;
        }
        subtitle.setText(favs + (favs == 1 ? " favorito" : " favoritos") + " · " + ops + (ops == 1 ? " opinião" : " opiniões"));
        if (all.isEmpty()) {
            TextView t = Ui.text(this, 15, Ui.SUB, false);
            t.setGravity(Gravity.CENTER);
            t.setLineSpacing(0, 1.2f);
            t.setText("Nada por aqui ainda.\n\nNa conversa de um livro, segure o dedo num parágrafo e escolha "
                    + "\"★ Favoritar\" ou \"✎ Escrever opinião\". Tudo aparece aqui, de todos os livros.");
            t.setPadding(Ui.dp(32), Ui.dp(80), Ui.dp(32), 0);
            content.addView(t);
            return;
        }
        // group by book, books ordered by their newest note
        LinkedHashMap<String, ArrayList<Notes.Note>> byBook = new LinkedHashMap<String, ArrayList<Notes.Note>>();
        for (Notes.Note n : all) {
            ArrayList<Notes.Note> l = byBook.get(n.book);
            if (l == null) byBook.put(n.book, l = new ArrayList<Notes.Note>());
            l.add(n);
        }
        SimpleDateFormat df = new SimpleDateFormat("d MMM · HH:mm", new Locale("pt", "BR"));
        int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.82f);
        for (String id : byBook.keySet()) {
            Book book = Library.get(this, id);
            chip(book == null ? "Livro removido" : book.title);
            ArrayList<Notes.Note> l = byBook.get(id);
            for (int i = l.size() - 1; i >= 0; i--) { // oldest first, like a chat
                final Notes.Note n = l.get(i);
                final Book fb = book;
                // the book's paragraph: incoming bubble
                LinearLayout in = new LinearLayout(this);
                in.setOrientation(LinearLayout.VERTICAL);
                in.setPadding(Ui.dp(13), Ui.dp(8), Ui.dp(13), Ui.dp(6));
                in.setBackground(Ui.corners(Ui.BUBBLE, 6, 18, 18, 18));
                TextView q = Ui.text(this, 15.5f, Ui.TEXT, false);
                q.setText(n.text);
                q.setLineSpacing(0, 1.15f);
                q.setMaxLines(10);
                q.setEllipsize(android.text.TextUtils.TruncateAt.END);
                in.addView(q);
                TextView meta = Ui.text(this, 11, n.fav ? Ui.ACCENT : Ui.SUB, false);
                meta.setText((n.fav ? "★  " : "") + "parágrafo " + (n.idx + 1));
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
                mlp.gravity = Gravity.END;
                in.addView(meta, mlp);
                addRow(in, false, maxW, n, fb);
                // the reader's opinion: outgoing bubble
                if (!n.note.isEmpty()) {
                    LinearLayout out = new LinearLayout(this);
                    out.setOrientation(LinearLayout.VERTICAL);
                    out.setPadding(Ui.dp(13), Ui.dp(8), Ui.dp(13), Ui.dp(6));
                    out.setBackground(Ui.corners(Ui.ACCENT, 18, 6, 18, 18));
                    TextView o = Ui.text(this, 15.5f, Ui.ON_ACCENT, false);
                    o.setText(n.note);
                    o.setLineSpacing(0, 1.15f);
                    out.addView(o);
                    TextView t = Ui.text(this, 11, 0xCCFFFFFF, false);
                    t.setText(df.format(new Date(n.time)) + "  ✓✓");
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
                    tlp.gravity = Gravity.END;
                    out.addView(t, tlp);
                    addRow(out, true, maxW, n, fb);
                }
            }
        }
    }

    private void chip(String s) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(Ui.dp(24), Ui.dp(16), Ui.dp(24), Ui.dp(8));
        TextView chip = Ui.text(this, 13, Ui.CHIP_TEXT, true);
        chip.setText(s);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(Ui.round(Ui.CHIP, 14));
        chip.setPadding(Ui.dp(14), Ui.dp(6), Ui.dp(14), Ui.dp(6));
        wrap.addView(chip, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
        content.addView(wrap);
    }

    private void addRow(View bubble, boolean right, int maxW, final Notes.Note n, final Book book) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(right ? Gravity.END : Gravity.START);
        row.setPadding(Ui.dp(right ? 48 : 12), Ui.dp(3), Ui.dp(right ? 12 : 48), Ui.dp(3));
        bubble.setMinimumWidth(Ui.dp(80));
        row.addView(bubble, new LinearLayout.LayoutParams(-2, -2));
        bubble.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openAt(book, n);
            }
        });
        bubble.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                options(book, n);
                return true;
            }
        });
        content.addView(row);
    }

    private void openAt(Book book, Notes.Note n) {
        if (book == null) return;
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("id", book.id);
        i.putExtra("goto", n.idx);
        startActivity(i);
    }

    private void options(final Book book, final Notes.Note n) {
        String[] opts = {"Abrir no livro", n.note.isEmpty() ? "✎ Escrever opinião" : "✎ Editar opinião",
                n.fav ? "Remover dos favoritos" : "★ Favoritar", "Apagar"};
        new AlertDialog.Builder(this).setItems(opts, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                if (w == 0) openAt(book, n);
                else if (w == 1) edit(n);
                else if (w == 2) {
                    Notes.put(NotesActivity.this, n.book, n.idx, n.text, !n.fav, n.note);
                    render();
                } else {
                    Notes.remove(NotesActivity.this, n);
                    render();
                }
            }
        }).show();
    }

    private void edit(final Notes.Note n) {
        final EditText e = new EditText(this);
        e.setText(n.note);
        e.setHint("O que você achou deste trecho?");
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.SUB);
        e.setMinLines(3);
        e.setGravity(Gravity.TOP);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle("Sua opinião").setView(f)
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Notes.put(NotesActivity.this, n.book, n.idx, n.text, n.fav, e.getText().toString());
                        render();
                    }
                }).setNegativeButton("Cancelar", null).show();
    }
}
