package com.chatlivro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;

/** The "chats" list: every imported book is a conversation. */
public class MainActivity extends Activity {
    private static final int PICK = 7;
    private ListView list;
    private EditText search;
    private View empty;
    private final ArrayList<Book> shown = new ArrayList<Book>();
    private BookAdapter adapter;
    private boolean themeDark;

    @Override
    protected void onCreate(Bundle state) {
        Ui.init(this);
        CrashLog.install(this);
        themeDark = Ui.dark;
        super.onCreate(state);
        Ui.bars(this, Ui.BG);
        build();
        CrashLog.check(this);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleIntent(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Ui.prefs(this).getBoolean("dark", true) != themeDark) {
            recreate();
            return;
        }
        refresh();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(8), Ui.dp(4));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, 30, Ui.TEXT, true);
        title.setText("ChatLivro");
        title.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        TextView sub = Ui.text(this, 14, Ui.SUB, false);
        sub.setText("Seus livros viram conversas");
        titles.addView(title);
        titles.addView(sub);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        final ImageView themeBtn = Ui.iconButton(this, Ui.dark ? Icon.SUN : Icon.MOON, Ui.TEXT, 0, 11);
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.prefs(MainActivity.this).edit().putBoolean("dark", !Ui.dark).apply();
                recreate();
            }
        });
        ImageView notesBtn = Ui.iconButton(this, Icon.STAR, Ui.ACCENT, 0, 11);
        notesBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, NotesActivity.class));
            }
        });
        top.addView(notesBtn, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        top.addView(themeBtn, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        col.addView(top);

        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Ui.round(Ui.INPUT, 22));
        pill.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        ImageView si = new ImageView(this);
        si.setImageDrawable(new Icon(Icon.SEARCH, Ui.SUB));
        pill.addView(si, new LinearLayout.LayoutParams(Ui.dp(20), Ui.dp(20)));
        search = new EditText(this);
        search.setHint("Buscar livros");
        search.setHintTextColor(Ui.SUB);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(Ui.dp(10), 0, 0, 0);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                refresh();
            }
        });
        pill.addView(search, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Ui.dp(44));
        plp.setMargins(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(6));
        col.addView(pill, plp);

        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(4), 0, Ui.dp(96));
        adapter = new BookAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                open(shown.get(pos));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                options(shown.get(pos));
                return true;
            }
        });
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        empty = buildEmpty();
        body.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        col.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        ImageView fab = Ui.iconButton(this, Icon.PLUS, Ui.ON_ACCENT, Ui.ACCENT, 17);
        fab.setElevation(Ui.dp(6));
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick();
            }
        });
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(Ui.dp(60), Ui.dp(60), Gravity.BOTTOM | Gravity.END);
        flp.setMargins(0, 0, Ui.dp(20), Ui.dp(24));
        root.addView(fab, flp);
        setContentView(root);
    }

    private View buildEmpty() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.dp(32), 0, Ui.dp(32), Ui.dp(80));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(new Icon(Icon.BOOK, Ui.ACCENT));
        ic.setBackground(Ui.oval(Ui.SURFACE));
        ic.setPadding(Ui.dp(26), Ui.dp(26), Ui.dp(26), Ui.dp(26));
        v.addView(ic, new LinearLayout.LayoutParams(Ui.dp(110), Ui.dp(110)));
        TextView t = Ui.text(this, 20, Ui.TEXT, true);
        t.setText("Nenhuma conversa ainda");
        t.setPadding(0, Ui.dp(20), 0, Ui.dp(6));
        v.addView(t);
        TextView s = Ui.text(this, 15, Ui.SUB, false);
        s.setGravity(Gravity.CENTER);
        s.setText("Importe um livro EPUB e leia como se fosse um chat: cada toque em enviar traz o próximo parágrafo.");
        v.addView(s);
        TextView btn = Ui.text(this, 15, Ui.ON_ACCENT, true);
        btn.setText("Importar EPUB");
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(Ui.ripple(Ui.round(Ui.ACCENT, 24)));
        btn.setPadding(Ui.dp(28), Ui.dp(12), Ui.dp(28), Ui.dp(12));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(24);
        v.addView(btn, lp);
        return v;
    }

    private void refresh() {
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        ArrayList<Book> all = Library.all(this);
        for (Book b : all) {
            if (q.isEmpty() || b.title.toLowerCase(Locale.ROOT).contains(q) || b.author.toLowerCase(Locale.ROOT).contains(q))
                shown.add(b);
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void open(Book b) {
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("id", b.id);
        startActivity(i);
    }

    private void options(final Book b) {
        String[] opts = {"Abrir conversa", "Recomeçar do início", "Apagar livro"};
        new AlertDialog.Builder(this).setTitle(b.title).setItems(opts, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) open(b);
                else if (which == 1) {
                    b.pos = 0;
                    b.preview = "";
                    Library.save(MainActivity.this);
                    refresh();
                } else {
                    new AlertDialog.Builder(MainActivity.this).setTitle("Apagar \"" + b.title + "\"?")
                            .setMessage("O livro e o progresso de leitura serão removidos do app.")
                            .setNegativeButton("Cancelar", null)
                            .setPositiveButton("Apagar", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface d2, int w) {
                                    Library.delete(MainActivity.this, b);
                                    Notes.removeBook(MainActivity.this, b.id);
                                    Ui.prefs(MainActivity.this).edit().remove("sleepMarks_" + b.id).apply();
                                    refresh();
                                }
                            }).show();
                }
            }
        }).show();
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/epub+zip", "application/octet-stream", "application/zip"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, PICK);
        } catch (Exception e) {
            Toast.makeText(this, "Nenhum seletor de arquivos disponível", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null) return;
        ArrayList<Uri> uris = new ArrayList<Uri>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (!uris.isEmpty()) importUris(uris);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        Uri u = null;
        if (Intent.ACTION_VIEW.equals(i.getAction())) u = i.getData();
        else if (Intent.ACTION_SEND.equals(i.getAction())) u = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (u != null) {
            i.setAction(null);
            ArrayList<Uri> l = new ArrayList<Uri>();
            l.add(u);
            importUris(l);
        }
    }

    private String displayName(Uri u) {
        Cursor c = null;
        try {
            c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) return n.replaceAll("(?i)\\.epub$", "");
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        String p = u.getLastPathSegment();
        return p == null ? null : p.replaceAll("(?i)\\.epub$", "");
    }

    private void importUris(final ArrayList<Uri> uris) {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Ui.dp(24), Ui.dp(24), Ui.dp(24), Ui.dp(24));
        box.addView(new ProgressBar(this), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
        TextView t = Ui.text(this, 16, Ui.TEXT, false);
        t.setText(uris.size() > 1 ? "Importando " + uris.size() + " livros…" : "Preparando a conversa…");
        t.setPadding(Ui.dp(18), 0, 0, 0);
        box.addView(t);
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(false).create();
        dlg.show();
        new Thread() {
            @Override
            public void run() {
                int ok = 0;
                String lastId = null, err = null;
                for (Uri u : uris) {
                    File tmp = new File(getCacheDir(), "import.epub");
                    try {
                        InputStream in = getContentResolver().openInputStream(u);
                        FileOutputStream out = new FileOutputStream(tmp);
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        out.close();
                        Book b = Library.importEpub(getApplicationContext(), tmp, displayName(u));
                        ok++;
                        lastId = b.id;
                    } catch (Throwable e) {
                        err = e.getMessage();
                    } finally {
                        tmp.delete();
                    }
                }
                final int fOk = ok;
                final String fId = lastId, fErr = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        dlg.dismiss();
                        refresh();
                        if (fOk == 0) {
                            Toast.makeText(MainActivity.this, "Não foi possível ler o EPUB" + (fErr != null ? ": " + fErr : ""), Toast.LENGTH_LONG).show();
                        } else if (uris.size() == 1) {
                            Book b = Library.get(MainActivity.this, fId);
                            if (b != null) open(b);
                        } else {
                            Toast.makeText(MainActivity.this, fOk + " livro(s) importado(s)", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }.start();
    }

    private final class BookAdapter extends BaseAdapter {
        public int getCount() {
            return shown.size();
        }

        public Object getItem(int p) {
            return shown.get(p);
        }

        public long getItemId(int p) {
            return p;
        }

        public View getView(int p, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                h = new Holder();
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
                row.setBackground(new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(Ui.RIPPLE), null, new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
                h.avatar = new Views.Avatar(MainActivity.this, false);
                row.addView(h.avatar, new LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(56)));
                LinearLayout mid = new LinearLayout(MainActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(Ui.dp(14), 0, 0, 0);
                LinearLayout l1 = new LinearLayout(MainActivity.this);
                l1.setGravity(Gravity.CENTER_VERTICAL);
                h.title = Ui.text(MainActivity.this, 16.5f, Ui.TEXT, true);
                h.title.setSingleLine(true);
                h.title.setEllipsize(TextUtils.TruncateAt.END);
                l1.addView(h.title, new LinearLayout.LayoutParams(0, -2, 1));
                h.time = Ui.text(MainActivity.this, 12, Ui.SUB, false);
                h.time.setPadding(Ui.dp(8), 0, 0, 0);
                l1.addView(h.time);
                mid.addView(l1);
                LinearLayout l2 = new LinearLayout(MainActivity.this);
                l2.setGravity(Gravity.CENTER_VERTICAL);
                l2.setPadding(0, Ui.dp(3), 0, 0);
                h.preview = Ui.text(MainActivity.this, 14, Ui.SUB, false);
                h.preview.setSingleLine(true);
                h.preview.setEllipsize(TextUtils.TruncateAt.END);
                l2.addView(h.preview, new LinearLayout.LayoutParams(0, -2, 1));
                h.badge = Ui.text(MainActivity.this, 11.5f, Ui.ON_ACCENT, true);
                h.badge.setGravity(Gravity.CENTER);
                h.badge.setMinWidth(Ui.dp(22));
                h.badge.setPadding(Ui.dp(7), Ui.dp(2), Ui.dp(7), Ui.dp(2));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
                blp.leftMargin = Ui.dp(8);
                l2.addView(h.badge, blp);
                mid.addView(l2);
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
                row.setTag(h);
                convert = row;
            } else h = (Holder) convert.getTag();

            Book b = shown.get(p);
            h.avatar.set(b);
            h.title.setText(b.title);
            long t = Math.max(b.lastRead, b.added);
            h.time.setText(DateUtils.isToday(t)
                    ? DateUtils.formatDateTime(MainActivity.this, t, DateUtils.FORMAT_SHOW_TIME)
                    : DateUtils.formatDateTime(MainActivity.this, t, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH));
            if (b.pos == 0) {
                h.preview.setText((b.author.isEmpty() ? "" : b.author + " · ") + "Toque para começar a conversa");
                h.badge.setText("novo");
                h.badge.setBackground(Ui.round(Ui.ACCENT, 12));
                h.badge.setTextColor(Ui.ON_ACCENT);
            } else if (b.pos >= b.count) {
                h.preview.setText("Você terminou este livro 🎉");
                h.badge.setText("✓");
                h.badge.setBackground(Ui.round(Ui.CHIP, 12));
                h.badge.setTextColor(Ui.CHIP_TEXT);
            } else {
                h.preview.setText(b.preview.isEmpty() ? b.author : b.preview);
                h.badge.setText(b.percent() + "%");
                h.badge.setBackground(Ui.round(Ui.ACCENT, 12));
                h.badge.setTextColor(Ui.ON_ACCENT);
            }
            return convert;
        }
    }

    private static final class Holder {
        Views.Avatar avatar;
        TextView title, time, preview, badge;
    }
}
