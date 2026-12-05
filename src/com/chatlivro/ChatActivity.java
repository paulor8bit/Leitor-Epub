package com.chatlivro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;

/** One book = one chat. "Send" reveals the next paragraph; auto mode and narration keep it flowing. */
public class ChatActivity extends Activity {
    private Book book;
    private String[] items;
    private int pos;
    private final ArrayList<String> tocLabels = new ArrayList<String>();
    private final ArrayList<Integer> tocIdx = new ArrayList<Integer>();

    private ListView list;
    private ChatAdapter adapter;
    private TextView titleView, subView, hint;
    private Views.Avatar avatar;
    private Views.ProgressLine progress;
    private ImageView autoBtn, voiceBtn, sendBtn, jumpBtn;
    private Icon autoIcon, voiceIcon;
    private View typingBubble, loading;

    private final Handler h = new Handler();
    private boolean auto, narrate, typingShown, resumeAuto;
    private long sleepAt; // uptime when the sleep timer pauses reading; 0 = off
    private org.json.JSONObject sleepMarks; // paragraph index -> "💤 …" lines shown under that paragraph

    private org.json.JSONObject marks() {
        if (sleepMarks == null) {
            try {
                sleepMarks = new org.json.JSONObject(Ui.prefs(this).getString("sleepMarks_" + book.id, "{}"));
            } catch (Exception e) {
                sleepMarks = new org.json.JSONObject();
            }
        }
        return sleepMarks;
    }

    private String markAt(int idx) {
        return marks().optString(String.valueOf(idx), "");
    }

    /** Adds a sleep-mode line under the paragraph being read now. */
    private void addMark(String text) {
        int idx = speakingIndex >= 0 ? speakingIndex : pos - 1;
        if (idx < 0) idx = 0;
        String t = new java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(new java.util.Date());
        String old = markAt(idx);
        try {
            marks().put(String.valueOf(idx), (old.isEmpty() ? "" : old + "\n") + text.replace("%t", t));
        } catch (Exception ignored) {
        }
        saveMarks();
    }

    private void saveMarks() {
        Ui.prefs(this).edit().putString("sleepMarks_" + book.id, marks().toString()).apply();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private static String minLabel(int m) {
        return m >= 60 ? (m / 60) + " h" + (m % 60 > 0 ? " " + m % 60 + " min" : "") : m + " min";
    }
    private final Runnable sleepR = new Runnable() {
        public void run() {
            long left = sleepAt - android.os.SystemClock.uptimeMillis();
            if (sleepAt == 0) return;
            if (left > 500) {
                updateHeader();
                h.postDelayed(this, Math.min(left, 30000));
                return;
            }
            sleepAt = 0;
            addMark("💤 Modo soneca desligado às %t · a leitura parou aqui");
            setAuto(false);
            stopSpeaking();
            Toast.makeText(ChatActivity.this, "Modo soneca: leitura pausada", Toast.LENGTH_LONG).show();
        }
    };
    private TextToSpeech tts;
    private NaturalVoice nv;
    private boolean nvLoading, demoWhenReady;
    private boolean ttsReady, speakLastWhenReady;
    private int gen, speakingIndex = -1, animateFrom, dirty, bubbleMaxW;
    /** word being spoken, as offsets inside items[speakingIndex] (-1 = none) */
    private int wordStart = -1, wordEnd = -1, chunkOffset;
    private boolean wordHi = true;
    /** Android TTS reports words when it synthesizes them, ahead of playback: per utterance we keep
     *  {sampleRate, playbackStartUptime} and schedule each word at start + frame / sampleRate. */
    private final java.util.HashMap<String, long[]> uttClock = new java.util.HashMap<String, long[]>();
    private final java.util.HashMap<String, ArrayList<int[]>> pendingWords = new java.util.HashMap<String, ArrayList<int[]>>();
    private static final Object WORD_TOKEN = new Object();
    private int wpm, ratePct, fontSp;

    private final Runnable autoStep = new Runnable() {
        @Override
        public void run() {
            next(false);
        }
    };
    private final Runnable showTypingR = new Runnable() {
        @Override
        public void run() {
            setTyping(true);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        Ui.init(this);
        CrashLog.install(this);
        super.onCreate(state);
        book = Library.get(this, getIntent().getStringExtra("id"));
        if (book == null) {
            finish();
            return;
        }
        wpm = Ui.prefs(this).getInt("wpm", 220);
        ratePct = Ui.prefs(this).getInt("rate", 100);
        fontSp = Ui.prefs(this).getInt("font", 17);
        narrate = Ui.prefs(this).getBoolean("narrate", false);
        wordHi = Ui.prefs(this).getBoolean("wordHi", true);
        resumeAuto = state != null && state.getBoolean("auto");
        Ui.bars(this, Ui.HEADER);
        computeBubbleWidth();
        build();
        load();
        if (narrate) initTts();
    }

    private void computeBubbleWidth() {
        int w = list != null && list.getWidth() > 0 ? list.getWidth() : getResources().getDisplayMetrics().widthPixels;
        // row padding (12 + 40) and bubble padding (13 + 13)
        bubbleMaxW = Math.max(Ui.dp(120), w - Ui.dp(12 + 40 + 26));
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        computeBubbleWidth();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("auto", auto);
    }

    @Override
    protected void onPause() {
        super.onPause();
        persist();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (nv != null) nv.shutdown();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- layout

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.HEADER);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.HEADER);
        header.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        ImageView back = Ui.iconButton(this, Icon.BACK, Ui.TEXT, 0, 11);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        avatar = new Views.Avatar(this, false);
        avatar.set(book);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40));
        alp.rightMargin = Ui.dp(10);
        header.addView(avatar, alp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        titleView = Ui.text(this, 16.5f, Ui.TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setText(book.title);
        subView = Ui.text(this, 13, Ui.SUB, false);
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleView);
        texts.addView(subView);
        header.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView tocBtn = Ui.iconButton(this, Icon.LIST, Ui.TEXT, 0, 11);
        tocBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                chapters();
            }
        });
        header.addView(tocBtn, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        final ImageView more = Ui.iconButton(this, Icon.MORE, Ui.TEXT, 0, 11);
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                menu(more);
            }
        });
        header.addView(more, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
        root.addView(header, new LinearLayout.LayoutParams(-1, Ui.dp(62)));

        progress = new Views.ProgressLine(this);
        root.addView(progress, new LinearLayout.LayoutParams(-1, Ui.dp(2.5f)));

        FrameLayout body = new FrameLayout(this);
        body.setBackground(Ui.wallpaper());
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setCacheColorHint(0);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, Ui.dp(6));
        list.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_NORMAL);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) {}

            public void onScroll(AbsListView v, int first, int visible, int total) {
                if (jumpBtn == null) return;
                boolean away = first + visible < total - 1;
                if (away != (jumpBtn.getVisibility() == View.VISIBLE)) {
                    jumpBtn.setVisibility(away ? View.VISIBLE : View.GONE);
                }
            }
        });
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l == or - ol) return;
                int old = bubbleMaxW;
                computeBubbleWidth();
                if (old != bubbleMaxW && adapter != null) adapter.notifyDataSetChanged();
            }
        });

        loading = new ProgressBar(this);
        body.addView(loading, new FrameLayout.LayoutParams(Ui.dp(44), Ui.dp(44), Gravity.CENTER));

        jumpBtn = Ui.iconButton(this, Icon.DOWN, Ui.TEXT, Ui.SURFACE, 10);
        jumpBtn.setElevation(Ui.dp(4));
        jumpBtn.setVisibility(View.GONE);
        jumpBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                scrollToBottom();
            }
        });
        FrameLayout.LayoutParams jlp = new FrameLayout.LayoutParams(Ui.dp(42), Ui.dp(42), Gravity.BOTTOM | Gravity.END);
        jlp.setMargins(0, 0, Ui.dp(14), Ui.dp(14));
        body.addView(jumpBtn, jlp);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.HEADER);
        bar.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(8));
        autoBtn = Ui.iconButton(this, Icon.PLAY, Ui.ACCENT, Ui.INPUT, 13);
        autoIcon = (Icon) autoBtn.getDrawable();
        autoBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                setAuto(!auto);
            }
        });
        autoBtn.setContentDescription("Modo automático");
        bar.addView(autoBtn, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));

        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Ui.ripple(Ui.round(Ui.INPUT, 24)));
        pill.setPadding(Ui.dp(18), 0, Ui.dp(2), 0);
        pill.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                next(true);
            }
        });
        hint = Ui.text(this, 15, Ui.SUB, false);
        hint.setSingleLine(true);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        pill.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
        voiceBtn = Ui.iconButton(this, narrate ? Icon.VOLUME : Icon.MUTE, narrate ? Ui.ACCENT : Ui.SUB, 0, 11);
        voiceIcon = (Icon) voiceBtn.getDrawable();
        voiceBtn.setContentDescription("Narração");
        voiceBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                setNarrate(!narrate);
            }
        });
        pill.addView(voiceBtn, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, Ui.dp(48), 1);
        plp.setMargins(Ui.dp(8), 0, Ui.dp(8), 0);
        bar.addView(pill, plp);

        sendBtn = Ui.iconButton(this, Icon.SEND, Ui.ON_ACCENT, Ui.ACCENT, 13);
        sendBtn.setElevation(Ui.dp(3));
        sendBtn.setContentDescription("Próximo parágrafo");
        sendBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                v.animate().scaleX(0.85f).scaleY(0.85f).setDuration(70).withEndAction(new Runnable() {
                    public void run() {
                        sendBtn.animate().scaleX(1).scaleY(1).setDuration(140).start();
                    }
                }).start();
                next(true);
            }
        });
        bar.addView(sendBtn, new LinearLayout.LayoutParams(Ui.dp(50), Ui.dp(50)));
        root.addView(bar);

        setContentView(root);
        updateHeader();
    }

    private View buildIntro() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(Ui.dp(24), Ui.dp(28), Ui.dp(24), Ui.dp(18));
        Views.Avatar cover = new Views.Avatar(this, book.hasCover);
        cover.set(book);
        v.addView(cover, book.hasCover ? new LinearLayout.LayoutParams(Ui.dp(108), Ui.dp(156))
                : new LinearLayout.LayoutParams(Ui.dp(96), Ui.dp(96)));
        TextView t = Ui.text(this, 20, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setText(book.title);
        t.setPadding(0, Ui.dp(14), 0, Ui.dp(2));
        v.addView(t);
        if (!book.author.isEmpty()) {
            TextView a = Ui.text(this, 14, Ui.SUB, false);
            a.setGravity(Gravity.CENTER);
            a.setText(book.author);
            v.addView(a);
        }
        int paras = 0;
        for (String s : items) if (s.charAt(0) == 'P') paras++;
        TextView chip = Ui.text(this, 12.5f, Ui.CHIP_TEXT, false);
        chip.setGravity(Gravity.CENTER);
        chip.setText(paras + " mensagens · ~" + Ui.readingTime(book.words, wpm) + " de leitura\nToque em ➤ para receber o próximo parágrafo");
        chip.setLineSpacing(Ui.dp(2), 1);
        chip.setBackground(Ui.round(Ui.CHIP, 14));
        chip.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(14);
        v.addView(chip, lp);
        return v;
    }

    private View buildTypingFooter() {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(Ui.dp(12), Ui.dp(3), 0, Ui.dp(6));
        Views.Typing dots = new Views.Typing(this);
        dots.setBackground(Ui.corners(Ui.BUBBLE, 6, 18, 18, 18));
        dots.setElevation(Ui.dp(0.5f));
        wrap.addView(dots, new FrameLayout.LayoutParams(Ui.dp(62), Ui.dp(38)));
        typingBubble = dots;
        dots.setVisibility(View.GONE);
        return wrap;
    }

    // ---------------------------------------------------------------- data

    private void load() {
        new Thread() {
            @Override
            public void run() {
                String[] it = null;
                try {
                    it = Library.loadItems(getApplicationContext(), book.id);
                } catch (Exception ignored) {
                }
                JSONArray toc = Library.loadToc(getApplicationContext(), book.id);
                final String[] fIt = it;
                final JSONArray fToc = toc;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        loading.setVisibility(View.GONE);
                        if (fIt == null || fIt.length == 0) {
                            Toast.makeText(ChatActivity.this, "Não foi possível abrir o livro", Toast.LENGTH_LONG).show();
                            finish();
                            return;
                        }
                        loaded(fIt, fToc);
                    }
                });
            }
        }.start();
    }

    private void loaded(String[] it, JSONArray toc) {
        items = it;
        if (ttsReady && tts != null && Ui.prefs(this).getString("ttsLang", null) == null && looksPortuguese())
            tts.setLanguage(new Locale("pt", "BR"));
        for (int i = 0; i < toc.length(); i++) {
            JSONObject o = toc.optJSONObject(i);
            if (o == null) continue;
            tocLabels.add(o.optString("t"));
            tocIdx.add(o.optInt("i"));
        }
        pos = Math.max(0, Math.min(book.pos, items.length));
        animateFrom = pos + 1;
        list.addHeaderView(buildIntro(), null, false);
        list.addFooterView(buildTypingFooter(), null, false);
        adapter = new ChatAdapter();
        list.setAdapter(adapter);
        int go = getIntent().getIntExtra("goto", -1);
        if (go >= 0 && go < pos) {
            getIntent().removeExtra("goto");
            list.setSelectionFromTop(go + 1, Ui.dp(80)); // +1: intro header
        } else scrollToBottom();
        updateHeader();
        if (resumeAuto) setAuto(true);
    }

    private void persist() {
        if (items == null) return;
        book.pos = pos;
        book.lastRead = System.currentTimeMillis();
        book.preview = "";
        for (int i = pos - 1; i >= 0; i--) {
            if (items[i].charAt(0) == 'P') {
                String s = items[i].substring(1).replace('\n', ' ');
                book.preview = s.length() > 120 ? s.substring(0, 120) : s;
                break;
            }
        }
        Library.save(this);
        dirty = 0;
    }

    // ---------------------------------------------------------------- flow

    private void next(boolean user) {
        if (items == null) return;
        h.removeCallbacks(autoStep);
        h.removeCallbacks(showTypingR);
        setTyping(false);
        if (pos >= items.length) {
            if (auto) setAuto(false);
            if (user) Toast.makeText(this, "Você chegou ao fim do livro 🎉", Toast.LENGTH_SHORT).show();
            return;
        }
        int first = pos;
        pos++;
        while (pos < items.length && items[pos - 1].charAt(0) == 'H') pos++;
        adapter.notifyDataSetChanged();
        if (user) scrollToBottom();
        updateHeader();
        if (++dirty >= 8) persist();
        if (narrate && ttsReady) speakRange(first, pos);
        if (pos >= items.length) persist();
        if (auto) scheduleNext();
    }

    private void scheduleNext() {
        h.removeCallbacks(autoStep);
        h.removeCallbacks(showTypingR);
        if (!auto) return;
        if (pos >= items.length) {
            setAuto(false);
            return;
        }
        if (narrate && ttsReady) return; // the narration's end triggers the next step
        long d = readDelay(pos - 1);
        h.postDelayed(showTypingR, Math.max(0, d - 1200));
        h.postDelayed(autoStep, d);
    }

    private long readDelay(int i) {
        if (i < 0) return 900;
        int words = EpubParser.countWords(items[i]);
        long ms = words * 60000L / Math.max(60, wpm);
        return Math.max(1300, Math.min(90000, ms)) + 300;
    }

    private void setAuto(boolean on) {
        if (items == null) return;
        if (on && pos >= items.length) {
            Toast.makeText(this, "O livro já terminou. Use ⋮ → Recomeçar.", Toast.LENGTH_SHORT).show();
            on = false;
        }
        auto = on;
        autoIcon.setType(on ? Icon.PAUSE : Icon.PLAY);
        autoIcon.setColor(on ? Ui.ON_ACCENT : Ui.ACCENT);
        autoBtn.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Ui.RIPPLE), Ui.oval(on ? Ui.ACCENT : Ui.INPUT), null));
        keepScreen();
        if (on) {
            scrollToBottom();
            if (narrate && ttsReady && speakingIndex >= 0) {
                // wait for the current narration to finish
            } else if (narrate && ttsReady && pos > 0) {
                next(false);
            } else if (pos == 0) {
                next(false);
            } else {
                scheduleNext();
            }
        } else {
            h.removeCallbacks(autoStep);
            h.removeCallbacks(showTypingR);
            setTyping(false);
        }
        updateHeader();
    }

    private void setTyping(boolean on) {
        if (typingBubble == null || typingShown == on) return;
        typingShown = on;
        typingBubble.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            typingBubble.setAlpha(0);
            typingBubble.animate().alpha(1).setDuration(180).start();
            if (list.getLastVisiblePosition() >= list.getCount() - 3) scrollToBottom();
        }
        updateHeader();
    }

    private void scrollToBottom() {
        list.post(new Runnable() {
            public void run() {
                list.setSelection(list.getCount() - 1);
            }
        });
    }

    private void keepScreen() {
        if (auto || (narrate && speakingIndex >= 0))
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void updateHeader() {
        if (subView == null) return;
        int len = items == null ? 0 : items.length;
        int pct = len == 0 ? 0 : (int) (pos * 100L / len);
        progress.set(len == 0 ? 0 : pos / (float) len);
        if (narrate && speakingIndex >= 0) {
            subView.setText("narrando…");
            subView.setTextColor(Ui.ACCENT);
        } else if (typingShown) {
            subView.setText("digitando…");
            subView.setTextColor(Ui.ACCENT);
        } else {
            String ch = currentChapter();
            subView.setText(pct + "% lido" + (ch != null ? " · " + ch : (book.author.isEmpty() ? "" : " · " + book.author)));
            subView.setTextColor(Ui.SUB);
        }
        if (items == null) hint.setText("Carregando…");
        else if (pos >= items.length) hint.setText("Fim do livro 🎉");
        else if (auto) hint.setText(narrate ? "Automático · narrando" : "Automático · " + wpm + " palavras/min");
        else if (pos == 0) hint.setText("Toque para começar…");
        else hint.setText("Próximo parágrafo…");
        if (sleepAt > 0 && items != null) hint.setText("💤 " + sleepLeft() + " · " + hint.getText());
    }

    private String currentChapter() {
        String label = null;
        for (int i = 0; i < tocIdx.size(); i++) {
            if (tocIdx.get(i) < pos) label = tocLabels.get(i);
            else break;
        }
        return label;
    }

    // ---------------------------------------------------------------- narration

    private void initTts() {
        if (tts != null || nv != null || nvLoading) return;
        NaturalVoice.V v = NaturalVoice.selected(this);
        if (v != null) {
            startNatural(v);
            return;
        }
        tts = new TextToSpeech(getApplicationContext(), new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(final int status) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        ttsInit(status);
                    }
                });
            }
        });
    }

    /** Loads the local neural voice in the background, then narrates with it. */
    private void startNatural(final NaturalVoice.V v) {
        nvLoading = true;
        updateHeader();
        final NaturalVoice.Listener l = new NaturalVoice.Listener() {
            public void onStart(String id) {
                uttStart(id);
            }

            public void onRange(String id, int start, int end) {
                wordRange(id, start, end);
            }

            public void onDone(String id) {
                uttDone(id);
            }
        };
        new Thread(new Runnable() {
            public void run() {
                NaturalVoice n = null;
                String err = null;
                try {
                    n = new NaturalVoice(getApplicationContext(), v, l);
                } catch (Throwable t) {
                    err = t.getMessage() == null ? t.toString() : t.getMessage();
                }
                final NaturalVoice fn = n;
                final String fe = err;
                runOnUiThread(new Runnable() {
                    public void run() {
                        nvLoading = false;
                        if (fn == null) {
                            Toast.makeText(ChatActivity.this, "Voz natural falhou (" + fe + "). Usando a voz do Android.",
                                    Toast.LENGTH_LONG).show();
                            Ui.prefs(ChatActivity.this).edit().putBoolean("natural", false).apply();
                            initTts();
                            return;
                        }
                        if (isFinishing()) {
                            fn.shutdown();
                            return;
                        }
                        nv = fn;
                        nv.setRate(ratePct / 100f);
                        ttsReady = true;
                        if (demoWhenReady) {
                            demoWhenReady = false;
                            gen++;
                            nv.speak("Olá! Esta é a minha voz. Vamos ler juntos?", true, "demo");
                        } else if (speakLastWhenReady && narrate) {
                            speakLastWhenReady = false;
                            speakLastOrContinue();
                        }
                        updateHeader();
                    }
                });
            }
        }, "voice-load").start();
    }

    /** Drops the current engine so initTts() can start the chosen one. */
    private void resetEngine() {
        stopSpeaking();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
        if (nv != null) {
            nv.shutdown();
            nv = null;
        }
        ttsReady = false;
    }

    private void say(String text, boolean flush, String id) {
        if (nv != null) nv.speak(text, flush, id);
        else if (tts != null) tts.speak(text, flush ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, id);
    }

    private void ttsInit(int status) {
        if (isFinishing() || tts == null) return;
        if (status != TextToSpeech.SUCCESS) {
            tts = null;
            Toast.makeText(this, "Narração indisponível: instale um mecanismo de voz (ex.: Google Speech Services).", Toast.LENGTH_LONG).show();
            setNarrate(false);
            return;
        }
        ttsReady = true;
        Locale loc = null;
        String saved = Ui.prefs(this).getString("ttsLang", null);
        if (saved != null) loc = Locale.forLanguageTag(saved);
        else if (looksPortuguese()) loc = new Locale("pt", "BR");
        else if (book.lang != null && !book.lang.isEmpty()) loc = Locale.forLanguageTag(book.lang);
        if (loc == null || tts.isLanguageAvailable(loc) < TextToSpeech.LANG_AVAILABLE) loc = new Locale("pt", "BR");
        if (tts.isLanguageAvailable(loc) < TextToSpeech.LANG_AVAILABLE) loc = Locale.getDefault();
        tts.setLanguage(loc);
        String vName = Ui.prefs(this).getString("voice", null);
        if (vName != null && saved != null) {
            try {
                Set<Voice> vs = tts.getVoices();
                if (vs != null) for (Voice v : vs) if (v.getName().equals(vName)) tts.setVoice(v);
            } catch (Exception ignored) {
            }
        }
        tts.setSpeechRate(ratePct / 100f);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(final String id) {
                final long now = android.os.SystemClock.uptimeMillis();
                h.post(new Runnable() {
                    public void run() {
                        clockStart(id, now);
                        uttStart(id);
                    }
                });
            }

            // API 24: audio format of the utterance, needed to turn frames into time
            public void onBeginSynthesis(final String id, final int sampleRate, int format, int channels) {
                h.post(new Runnable() {
                    public void run() {
                        clock(id)[0] = sampleRate;
                    }
                });
            }

            @Override
            public void onDone(final String id) {
                h.post(new Runnable() {
                    public void run() {
                        uttDone(id);
                    }
                });
            }

            @Override
            public void onError(final String id) {
                h.post(new Runnable() {
                    public void run() {
                        uttDone(id);
                    }
                });
            }

            // UtteranceProgressListener.onRangeStart (API 26): the engine is about to say text[start, end)
            public void onRangeStart(final String id, final int start, final int end, final int frame) {
                h.post(new Runnable() {
                    public void run() {
                        scheduleWord(id, start, end, frame);
                    }
                });
            }
        });
        if (speakLastWhenReady && narrate) {
            speakLastWhenReady = false;
            speakLastOrContinue();
        }
    }

    /** ids look like gen:index:isLast:offsetOfThisChunkInTheParagraph */
    private int[] parseId(String id) {
        if (id == null) return null;
        String[] p = id.split(":");
        if (p.length != 4) return null;
        try {
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])};
        } catch (Exception e) {
            return null;
        }
    }

    private void uttStart(String id) {
        int[] p = parseId(id);
        if (p == null || p[0] != gen) return;
        speakingIndex = p[1];
        chunkOffset = p[3];
        wordStart = wordEnd = -1;
        refreshHighlights();
        keepScreen();
        updateHeader();
    }

    private void uttDone(String id) {
        int[] p = parseId(id);
        if (p == null || p[0] != gen || p[2] != 1) return;
        speakingIndex = -1;
        wordStart = wordEnd = -1;
        refreshHighlights();
        keepScreen();
        updateHeader();
        if (auto && narrate && items != null && pos < items.length) {
            setTyping(true);
            h.removeCallbacks(autoStep);
            h.postDelayed(autoStep, 650);
        } else if (auto && pos >= items.length) setAuto(false);
    }

    private void speakRange(int from, int to) {
        if (!ttsReady || (tts == null && nv == null)) return;
        gen++;
        h.removeCallbacksAndMessages(WORD_TOKEN);
        uttClock.clear();
        pendingWords.clear();
        int max = Math.max(200, TextToSpeech.getMaxSpeechInputLength() - 50);
        boolean first = true;
        for (int i = from; i < to; i++) {
            String t = items[i].substring(1);
            ArrayList<String> chunks = split(t, max);
            int at = 0;
            for (int k = 0; k < chunks.size(); k++) {
                boolean last = i == to - 1 && k == chunks.size() - 1;
                String c = chunks.get(k);
                int off = t.indexOf(c, at);
                if (off < 0) off = at;
                at = off + c.length();
                say(c, first, gen + ":" + i + ":" + (last ? 1 : 0) + ":" + off);
                first = false;
            }
            if (items[i].charAt(0) == 'H' && i < to - 1) {
                if (nv != null) nv.silence(450);
                else tts.playSilentUtterance(450, TextToSpeech.QUEUE_ADD, "pause");
            }
        }
    }

    private static ArrayList<String> split(String t, int max) {
        ArrayList<String> out = new ArrayList<String>();
        while (t.length() > max) {
            int cut = Math.max(t.lastIndexOf(". ", max), Math.max(t.lastIndexOf("! ", max), t.lastIndexOf("? ", max)));
            if (cut < max / 3) cut = t.lastIndexOf(' ', max);
            if (cut < max / 3) cut = max - 1;
            out.add(t.substring(0, cut + 1));
            t = t.substring(cut + 1).trim();
        }
        if (!t.isEmpty()) out.add(t);
        return out;
    }

    private long[] clock(String id) {
        long[] c = uttClock.get(id);
        if (c == null) uttClock.put(id, c = new long[]{0, 0});
        return c;
    }

    private void clockStart(String id, long uptime) {
        clock(id)[1] = uptime;
        ArrayList<int[]> pend = pendingWords.remove(id);
        if (pend != null) for (int[] w : pend) scheduleWord(id, w[0], w[1], w[2]);
    }

    private void scheduleWord(final String id, final int start, final int end, int frame) {
        if (!wordHi) return;
        long[] c = clock(id);
        if (c[0] <= 0 || frame < 0) { // engine gave no timing: highlight right away
            wordRange(id, start, end);
            return;
        }
        if (c[1] == 0) { // audio not playing yet: wait for onStart
            ArrayList<int[]> l = pendingWords.get(id);
            if (l == null) pendingWords.put(id, l = new ArrayList<int[]>());
            l.add(new int[]{start, end, frame});
            return;
        }
        long at = c[1] + frame * 1000L / c[0];
        h.postAtTime(new Runnable() {
            public void run() {
                wordRange(id, start, end);
            }
        }, WORD_TOKEN, at);
    }

    private void wordRange(String id, int start, int end) {
        if (!wordHi) return;
        int[] p = parseId(id);
        if (p == null || p[0] != gen || p[1] != speakingIndex || items == null) return;
        int len = items[speakingIndex].length() - 1;
        wordStart = Math.max(0, Math.min(len, p[3] + start));
        wordEnd = Math.max(wordStart, Math.min(len, p[3] + end));
        if (list == null) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            Object tag = list.getChildAt(i).getTag();
            if (tag instanceof Holder && ((Holder) tag).index == speakingIndex) setBubbleText((Holder) tag);
        }
    }

    /** Paragraph text, with the word being read highlighted. */
    private void setBubbleText(Holder hd) {
        String body = items[hd.index].substring(1);
        if (hd.index == speakingIndex && wordEnd > wordStart && wordEnd <= body.length()) {
            android.text.SpannableString ss = new android.text.SpannableString(body);
            ss.setSpan(new android.text.style.BackgroundColorSpan(Ui.dark ? 0xFF5B45C9 : 0xFFC9BCFF), wordStart, wordEnd,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new android.text.style.ForegroundColorSpan(Ui.dark ? 0xFFFFFFFF : 0xFF151827), wordStart, wordEnd,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            hd.text.setText(ss);
        } else hd.text.setText(body);
    }

    private void stopSpeaking() {
        gen++;
        h.removeCallbacksAndMessages(WORD_TOKEN);
        uttClock.clear();
        pendingWords.clear();
        if (tts != null) tts.stop();
        if (nv != null) nv.stop();
        speakingIndex = -1;
        wordStart = wordEnd = -1;
        refreshHighlights();
        keepScreen();
        updateHeader();
    }

    private void speakLastOrContinue() {
        h.removeCallbacks(autoStep);
        h.removeCallbacks(showTypingR);
        setTyping(false);
        if (pos > 0) speakRange(pos - 1, pos);
        else if (auto) next(false);
    }

    private void setNarrate(boolean on) {
        narrate = on;
        Ui.prefs(this).edit().putBoolean("narrate", on).apply();
        voiceIcon.setType(on ? Icon.VOLUME : Icon.MUTE);
        voiceIcon.setColor(on ? Ui.ACCENT : Ui.SUB);
        if (on) {
            if (tts == null && nv == null) {
                speakLastWhenReady = true;
                initTts();
            } else if (ttsReady) speakLastOrContinue();
            Toast.makeText(this, "Narração ativada", Toast.LENGTH_SHORT).show();
        } else {
            stopSpeaking();
            if (auto) scheduleNext();
        }
        updateHeader();
    }

    private void refreshHighlights() {
        if (list == null) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            Object tag = list.getChildAt(i).getTag();
            if (tag instanceof Holder) {
                styleBubble((Holder) tag);
                setBubbleText((Holder) tag);
            }
        }
    }

    // ---------------------------------------------------------------- menus

    private void menu(View anchor) {
        String[] items = {"Capítulos", "Configurações", Ui.dark ? "Tema claro" : "Tema escuro", "Recomeçar do início",
                sleepAt > 0 ? "Modo soneca · " + sleepLeft() : "Modo soneca"};
        new AlertDialog.Builder(this).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                switch (w) {
                    case 0: chapters(); break;
                    case 1: settings(); break;
                    case 2:
                        Ui.prefs(ChatActivity.this).edit().putBoolean("dark", !Ui.dark).apply();
                        persist();
                        recreate();
                        break;
                    case 3: restart(); break;
                    case 4: sleepTimer(); break;
                }
            }
        }).show();
    }

    private String sleepLeft() {
        long ms = Math.max(0, sleepAt - android.os.SystemClock.uptimeMillis());
        long min = (ms + 59999) / 60000;
        return min >= 60 ? (min / 60) + " h " + (min % 60 > 0 ? (min % 60) + " min" : "") : min + " min";
    }

    private void sleepTimer() {
        final int[] mins = {5, 10, 15, 20, 30, 45, 60, 90, 120};
        final int extra = sleepAt > 0 ? 1 : 0;
        String[] opts = new String[mins.length + extra];
        if (extra == 1) opts[0] = "Desligar (faltam " + sleepLeft() + ")";
        for (int i = 0; i < mins.length; i++)
            opts[i + extra] = mins[i] >= 60 ? (mins[i] / 60) + (mins[i] % 60 > 0 ? " h " + mins[i] % 60 + " min" : (mins[i] == 60 ? " hora" : " horas")) : mins[i] + " minutos";
        new AlertDialog.Builder(this).setTitle("Modo soneca: pausar a leitura depois de…").setItems(opts, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                h.removeCallbacks(sleepR);
                if (w < extra) {
                    sleepAt = 0;
                    addMark("💤 Modo soneca desligado às %t (antes do tempo)");
                    Toast.makeText(ChatActivity.this, "Modo soneca desligado", Toast.LENGTH_SHORT).show();
                } else {
                    int m = mins[w - extra];
                    sleepAt = android.os.SystemClock.uptimeMillis() + m * 60000L;
                    h.postDelayed(sleepR, Math.min(m * 60000L, 30000));
                    if (!auto) setAuto(true);
                    addMark("💤 Modo soneca ligado às %t · " + minLabel(m));
                    Toast.makeText(ChatActivity.this, "Modo soneca: a leitura pausa em " + sleepLeft(), Toast.LENGTH_SHORT).show();
                }
                updateHeader();
            }
        }).show();
    }

    private void restart() {
        new AlertDialog.Builder(this).setTitle("Recomeçar o livro?")
                .setMessage("A conversa será limpa e a leitura volta para o primeiro parágrafo.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Recomeçar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        setAuto(false);
                        stopSpeaking();
                        pos = 0;
                        sleepMarks = new org.json.JSONObject();
                        Ui.prefs(ChatActivity.this).edit().remove("sleepMarks_" + book.id).apply();
                        animateFrom = 1;
                        adapter.notifyDataSetChanged();
                        list.setSelection(0);
                        persist();
                        updateHeader();
                    }
                }).show();
    }

    private void chapters() {
        if (items == null) return;
        if (tocLabels.isEmpty()) {
            Toast.makeText(this, "Este livro não tem capítulos marcados", Toast.LENGTH_SHORT).show();
            return;
        }
        String cur = currentChapter();
        String[] labels = new String[tocLabels.size()];
        for (int i = 0; i < labels.length; i++) {
            String l = tocLabels.get(i);
            labels[i] = (l.equals(cur) ? "▶  " : "") + l;
        }
        new AlertDialog.Builder(this).setTitle("Capítulos").setItems(labels, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                jumpTo(tocIdx.get(which));
            }
        }).show();
    }

    private void jumpTo(int index) {
        boolean wasAuto = auto;
        setAuto(false);
        stopSpeaking();
        pos = Math.max(0, Math.min(index, items.length - 1));
        animateFrom = pos;
        next(true);
        persist();
        if (wasAuto) setAuto(true);
    }

    private interface Fmt {
        String f(int v);
    }

    private interface OnVal {
        void set(int v);
    }

    private void slider(LinearLayout parent, String label, final int min, int max, final int step, int value,
                        final Fmt fmt, final OnVal on) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, Ui.dp(14), 0, 0);
        TextView l = Ui.text(this, 15, Ui.TEXT, true);
        l.setText(label);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView v = Ui.text(this, 14, Ui.ACCENT, true);
        v.setText(fmt.f(value));
        row.addView(v);
        parent.addView(row);
        SeekBar sb = new SeekBar(this);
        sb.setMax((max - min) / step);
        sb.setProgress((value - min) / step);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int val = min + p * step;
                v.setText(fmt.f(val));
                on.set(val);
            }

            public void onStartTrackingTouch(SeekBar s) {}

            public void onStopTrackingTouch(SeekBar s) {}
        });
        parent.addView(sb);
    }

    private void settings() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(22), Ui.dp(4), Ui.dp(22), Ui.dp(8));
        sv.addView(box);

        slider(box, "Velocidade do automático", 80, 500, 10, wpm, new Fmt() {
            public String f(int v) {
                return v + " palavras/min";
            }
        }, new OnVal() {
            public void set(int v) {
                wpm = v;
                Ui.prefs(ChatActivity.this).edit().putInt("wpm", v).apply();
                if (auto && !(narrate && ttsReady)) scheduleNext();
                updateHeader();
            }
        });
        slider(box, "Velocidade da voz", 50, 250, 5, ratePct, new Fmt() {
            public String f(int v) {
                return String.format(Locale.US, "%.2fx", v / 100f);
            }
        }, new OnVal() {
            public void set(int v) {
                ratePct = v;
                Ui.prefs(ChatActivity.this).edit().putInt("rate", v).apply();
                if (tts != null) tts.setSpeechRate(v / 100f);
                if (nv != null) nv.setRate(v / 100f);
            }
        });
        slider(box, "Tamanho do texto", 13, 28, 1, fontSp, new Fmt() {
            public String f(int v) {
                return v + " sp";
            }
        }, new OnVal() {
            public void set(int v) {
                fontSp = v;
                Ui.prefs(ChatActivity.this).edit().putInt("font", v).apply();
                adapter.notifyDataSetChanged();
            }
        });

        android.widget.Switch hi = new android.widget.Switch(this);
        hi.setText("Destacar a palavra que está sendo lida");
        hi.setTextColor(Ui.TEXT);
        hi.setTextSize(15);
        hi.setChecked(wordHi);
        hi.setPadding(0, Ui.dp(16), 0, Ui.dp(4));
        hi.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                wordHi = on;
                Ui.prefs(ChatActivity.this).edit().putBoolean("wordHi", on).apply();
                if (!on) {
                    h.removeCallbacksAndMessages(WORD_TOKEN);
                    wordStart = wordEnd = -1;
                    refreshHighlights();
                }
            }
        });
        box.addView(hi, new LinearLayout.LayoutParams(-1, -2));

        TextView voice = Ui.text(this, 15, Ui.ON_ACCENT, true);
        voice.setText("Escolher voz da narração");
        voice.setGravity(Gravity.CENTER);
        voice.setBackground(Ui.ripple(Ui.round(Ui.ACCENT, 22)));
        voice.setPadding(0, Ui.dp(12), 0, Ui.dp(12));
        voice.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                chooseVoice();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(22);
        box.addView(voice, lp);

        new AlertDialog.Builder(this).setTitle("Configurações").setView(sv).setPositiveButton("Pronto", null).show();
    }

    private void chooseVoice() {
        NaturalVoice.V cur = NaturalVoice.selected(this);
        String[] opts = {"Voz natural (IA local, sem internet)" + (cur != null ? " · " + cur.label : ""),
                "Vozes do Android" + (cur == null ? " · em uso" : "")};
        new AlertDialog.Builder(this).setTitle("Voz da narração").setItems(opts, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                if (w == 0) naturalVoices();
                else {
                    if (Ui.prefs(ChatActivity.this).getBoolean("natural", false)) {
                        Ui.prefs(ChatActivity.this).edit().putBoolean("natural", false).apply();
                        resetEngine();
                        initTts();
                        Toast.makeText(ChatActivity.this, "Voltando à voz do Android…", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    chooseAndroidVoice();
                }
            }
        }).show();
    }

    private void naturalVoices() {
        final NaturalVoice.V[] vs = NaturalVoice.VOICES;
        NaturalVoice.V cur = NaturalVoice.selected(this);
        String[] names = new String[vs.length];
        for (int i = 0; i < vs.length; i++) {
            boolean ok = NaturalVoice.ready(this, vs[i]);
            names[i] = vs[i].label + "\n" + (vs[i] == cur ? "✓ em uso" : ok ? "✓ baixada · toque para usar"
                    : "baixar · cerca de " + (vs[i].mb + 1) + " MB");
        }
        new AlertDialog.Builder(this).setTitle("Voz natural").setItems(names, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                NaturalVoice.V v = vs[w];
                if (NaturalVoice.ready(ChatActivity.this, v)) useNatural(v);
                else downloadVoice(v);
            }
        }).setNegativeButton("Fechar", null).show();
    }

    private void useNatural(NaturalVoice.V v) {
        Ui.prefs(this).edit().putBoolean("natural", true).putString("naturalVoice", v.key).apply();
        resetEngine();
        demoWhenReady = true;
        Toast.makeText(this, "Carregando a voz " + v.label + "…", Toast.LENGTH_SHORT).show();
        startNatural(v);
    }

    private void downloadVoice(final NaturalVoice.V v) {
        if (NaturalVoice.downloading) {
            Toast.makeText(this, "Já existe um download em andamento", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(22), Ui.dp(10), Ui.dp(22), 0);
        final TextView info = Ui.text(this, 14, Ui.TEXT, false);
        info.setText("Baixando " + v.label + "… (use Wi-Fi)");
        box.addView(info);
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        box.addView(bar);
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Voz natural").setView(box)
                .setNegativeButton("Cancelar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        NaturalVoice.cancel = true;
                    }
                }).setCancelable(false).show();
        NaturalVoice.download(this, v, new NaturalVoice.Progress() {
            public void update(long done, long total, String error, boolean finished) {
                if (!finished) {
                    bar.setProgress(total > 0 ? (int) (done * 1000 / total) : 0);
                    info.setText(String.format(Locale.US, "Baixando %s… %.1f de %.0f MB", v.label, done / 1048576.0, total / 1048576.0));
                    return;
                }
                try {
                    dlg.dismiss();
                } catch (Exception ignored) {
                }
                if (error != null) {
                    Toast.makeText(ChatActivity.this, error, Toast.LENGTH_LONG).show();
                    return;
                }
                useNatural(v);
            }
        });
    }

    private void chooseAndroidVoice() {
        if (tts == null || !ttsReady) {
            Toast.makeText(this, "Ative a narração (ícone do alto-falante) primeiro", Toast.LENGTH_SHORT).show();
            initTts();
            return;
        }
        Set<Voice> set = null;
        try {
            set = tts.getVoices();
        } catch (Exception ignored) {
        }
        if (set == null || set.isEmpty()) {
            Toast.makeText(this, "Nenhuma voz encontrada", Toast.LENGTH_SHORT).show();
            return;
        }
        // step 1: pick the language (Portuguese always first)
        final java.util.TreeMap<String, String> langs = new java.util.TreeMap<String, String>();
        for (Voice v : set) {
            String l = v.getLocale().getLanguage();
            if (!l.isEmpty() && !langs.containsKey(l)) langs.put(l, cap(new Locale(l).getDisplayLanguage(new Locale("pt"))));
        }
        final ArrayList<String> codes = new ArrayList<String>(langs.keySet());
        Collections.sort(codes, new Comparator<String>() {
            public int compare(String a, String b) {
                if (a.equals("pt") != b.equals("pt")) return a.equals("pt") ? -1 : 1;
                return langs.get(a).compareTo(langs.get(b));
            }
        });
        String[] lnames = new String[codes.size()];
        for (int i = 0; i < lnames.length; i++) lnames[i] = langs.get(codes.get(i));
        final Set<Voice> all = set;
        new AlertDialog.Builder(this).setTitle("Idioma da narração").setItems(lnames, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                chooseVoice(all, codes.get(which));
            }
        }).show();
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Rough check on the first paragraphs: is the book text Portuguese? */
    private boolean looksPortuguese() {
        if (items == null) return false;
        int pt = 0, en = 0;
        for (int i = 0; i < items.length && i < 60; i++) {
            for (String w : items[i].substring(1).toLowerCase(Locale.ROOT).split("[^a-zà-ú]+")) {
                if (w.equals("não") || w.equals("que") || w.equals("uma") || w.equals("é") || w.equals("com")
                        || w.equals("para") || w.equals("ele") || w.equals("ela") || w.equals("os") || w.equals("das")) pt++;
                else if (w.equals("the") || w.equals("and") || w.equals("he") || w.equals("she") || w.equals("was")
                        || w.equals("with") || w.equals("of") || w.equals("is") || w.equals("to")) en++;
            }
        }
        return pt > en;
    }

    private void chooseVoice(Set<Voice> set, final String lang) {
        final ArrayList<Voice> vs = new ArrayList<Voice>();
        for (Voice v : set) if (v.getLocale().getLanguage().equals(lang)) vs.add(v);
        Collections.sort(vs, new Comparator<Voice>() {
            public int compare(Voice a, Voice b) {
                if (a.isNetworkConnectionRequired() != b.isNetworkConnectionRequired())
                    return a.isNetworkConnectionRequired() ? 1 : -1;
                return a.getName().compareTo(b.getName());
            }
        });
        String[] names = new String[vs.size()];
        for (int i = 0; i < names.length; i++) {
            Voice v = vs.get(i);
            names[i] = v.getLocale().getDisplayName() + " · " + v.getName()
                    + (v.isNetworkConnectionRequired() ? " (online)" : "");
        }
        new AlertDialog.Builder(this).setTitle("Voz").setItems(names, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                Voice v = vs.get(which);
                tts.setLanguage(v.getLocale());
                tts.setVoice(v);
                tts.setSpeechRate(ratePct / 100f);
                Ui.prefs(ChatActivity.this).edit().putString("voice", v.getName())
                        .putString("ttsLang", v.getLocale().toLanguageTag()).apply();
                gen++;
                tts.speak("Olá! Esta é a minha voz.", TextToSpeech.QUEUE_FLUSH, null, "demo");
            }
        }).show();
    }

    private void bubbleMenu(final int index) {
        final String text = items[index].substring(1);
        final Notes.Note cur = Notes.get(this, book.id, index);
        final boolean fav = cur != null && cur.fav;
        final String note = cur == null ? "" : cur.note;
        String[] opts = {"Ouvir este parágrafo", fav ? "Remover dos favoritos" : "★ Favoritar",
                note.isEmpty() ? "✎ Escrever opinião" : "✎ Editar opinião", "Copiar texto", "Voltar a conversa para cá"};
        new AlertDialog.Builder(this).setItems(opts, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                if (which == 1) {
                    Notes.put(ChatActivity.this, book.id, index, text, !fav, note);
                    adapter.notifyDataSetChanged();
                    Toast.makeText(ChatActivity.this, fav ? "Removido dos favoritos" : "Favoritado ★", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (which == 2) {
                    writeOpinion(index, text, fav, note);
                    return;
                }
                if (which > 2) which -= 2;
                if (which == 0) {
                    if (!ttsReady) {
                        Toast.makeText(ChatActivity.this, "Ative a narração primeiro", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    h.removeCallbacks(autoStep);
                    h.removeCallbacks(showTypingR);
                    setTyping(false);
                    speakRange(index, index + 1);
                } else if (which == 1) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText(book.title, text));
                    Toast.makeText(ChatActivity.this, "Copiado", Toast.LENGTH_SHORT).show();
                } else {
                    setAuto(false);
                    stopSpeaking();
                    pos = index + 1;
                    animateFrom = pos;
                    adapter.notifyDataSetChanged();
                    scrollToBottom();
                    persist();
                    updateHeader();
                }
            }
        }).show();
    }

    private void writeOpinion(final int index, final String text, final boolean fav, String note) {
        final EditText e = new EditText(this);
        e.setText(note);
        e.setHint("O que você achou deste trecho?");
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.SUB);
        e.setMinLines(3);
        e.setGravity(Gravity.TOP);
        e.setSelection(e.getText().length());
        FrameLayout f = new FrameLayout(this);
        f.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        f.addView(e);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Sua opinião").setView(f)
                .setPositiveButton("Salvar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Notes.put(ChatActivity.this, book.id, index, text, fav, e.getText().toString());
                        adapter.notifyDataSetChanged();
                    }
                }).setNegativeButton("Cancelar", null);
        if (!note.isEmpty()) b.setNeutralButton("Apagar", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                Notes.put(ChatActivity.this, book.id, index, text, fav, "");
                adapter.notifyDataSetChanged();
            }
        });
        b.show();
    }

    // ---------------------------------------------------------------- adapter

    private TextView markChip() {
        TextView t = Ui.text(this, 12, Ui.CHIP_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(Ui.dp(3), 1f);
        t.setBackground(Ui.round(Ui.CHIP, 14));
        t.setPadding(Ui.dp(14), Ui.dp(6), Ui.dp(14), Ui.dp(6));
        return t;
    }

    private void removeMarks(final int idx) {
        new AlertDialog.Builder(this).setTitle("Apagar os avisos do modo soneca deste parágrafo?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Apagar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        marks().remove(String.valueOf(idx));
                        saveMarks();
                    }
                }).show();
    }

    private static final class Holder {
        int index;
        LinearLayout bubble;
        TextView text, note, meta, mark;
    }

    private void styleBubble(Holder hd) {
        boolean speaking = hd.index == speakingIndex;
        GradientDrawable g = Ui.corners(speaking ? Ui.HILITE : Ui.BUBBLE, 6, 18, 18, 18);
        if (speaking) g.setStroke(Ui.dp(1.5f), Ui.ACCENT);
        hd.bubble.setBackground(g);
    }

    private final class ChatAdapter extends BaseAdapter {
        public int getCount() {
            return items == null ? 0 : pos + (pos >= items.length ? 1 : 0);
        }

        public Object getItem(int p) {
            return null;
        }

        public long getItemId(int p) {
            return p;
        }

        public int getViewTypeCount() {
            return 3;
        }

        public int getItemViewType(int p) {
            if (p >= items.length) return 2;
            return items[p].charAt(0) == 'H' ? 1 : 0;
        }

        public boolean isEnabled(int p) {
            return false;
        }

        public View getView(final int p, View convert, ViewGroup parent) {
            int type = getItemViewType(p);
            View v;
            if (type == 0) {
                Holder hd;
                if (convert == null) {
                    hd = new Holder();
                    LinearLayout row = new LinearLayout(ChatActivity.this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    hd.bubble = new LinearLayout(ChatActivity.this);
                    hd.bubble.setOrientation(LinearLayout.VERTICAL);
                    hd.bubble.setPadding(Ui.dp(13), Ui.dp(8), Ui.dp(13), Ui.dp(6));
                    hd.bubble.setElevation(Ui.dp(0.5f));
                    hd.text = Ui.text(ChatActivity.this, fontSp, Ui.TEXT, false);
                    hd.text.setLineSpacing(0, 1.18f);
                    hd.bubble.addView(hd.text);
                    hd.note = Ui.text(ChatActivity.this, 14, Ui.TEXT, false);
                    hd.note.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.ITALIC));
                    hd.note.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
                    LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
                    nlp.topMargin = Ui.dp(6);
                    hd.bubble.addView(hd.note, nlp);
                    hd.meta = Ui.text(ChatActivity.this, 11, Ui.SUB, false);
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
                    mlp.gravity = Gravity.END;
                    mlp.topMargin = Ui.dp(2);
                    hd.bubble.addView(hd.meta, mlp);
                    row.addView(hd.bubble, new LinearLayout.LayoutParams(-2, -2));
                    hd.mark = markChip();
                    LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(-2, -2);
                    klp.gravity = Gravity.CENTER_HORIZONTAL;
                    klp.topMargin = Ui.dp(8);
                    klp.bottomMargin = Ui.dp(4);
                    klp.rightMargin = -Ui.dp(28); // row has a larger right padding; keep the chip centered
                    row.addView(hd.mark, klp);
                    row.setTag(hd);
                    final Holder fh = hd;
                    hd.mark.setOnLongClickListener(new View.OnLongClickListener() {
                        public boolean onLongClick(View x) {
                            removeMarks(fh.index);
                            return true;
                        }
                    });
                    hd.bubble.setOnLongClickListener(new View.OnLongClickListener() {
                        public boolean onLongClick(View x) {
                            bubbleMenu(fh.index);
                            return true;
                        }
                    });
                    convert = row;
                } else hd = (Holder) convert.getTag();
                hd.index = p;
                boolean afterHeading = p > 0 && items[p - 1].charAt(0) == 'H';
                convert.setPadding(Ui.dp(12), Ui.dp(afterHeading ? 6 : 3), Ui.dp(40), Ui.dp(3));
                hd.text.setTextSize(fontSp);
                String body = items[p].substring(1);
                setBubbleText(hd);
                Notes.Note n = Notes.get(ChatActivity.this, book.id, p);
                if (n != null && n.note != null && !n.note.isEmpty()) {
                    hd.note.setText("✎ " + n.note);
                    hd.note.setBackground(Ui.round(Ui.HILITE, 10));
                    hd.note.setTextSize(Math.max(12, fontSp - 3));
                    hd.note.setVisibility(View.VISIBLE);
                } else hd.note.setVisibility(View.GONE);
                hd.meta.setText((n != null && n.fav ? "★  " : "") + (int) ((p + 1) * 100L / items.length) + "% · "
                        + (p + 1) + "/" + items.length + "  ✓✓");
                hd.meta.setTextColor(n != null && n.fav ? Ui.ACCENT : Ui.SUB);
                // explicit width: wrap_content got stuck very narrow on some devices
                int want = (int) Math.ceil(android.text.Layout.getDesiredWidth(body, hd.text.getPaint()));
                int metaW = (int) Math.ceil(hd.meta.getPaint().measureText(hd.meta.getText().toString()));
                int tw = Math.min(bubbleMaxW, Math.max(want, metaW) + Ui.dp(2));
                ViewGroup.LayoutParams tlp = hd.text.getLayoutParams();
                if (tlp.width != tw) {
                    tlp.width = tw;
                    hd.text.setLayoutParams(tlp);
                }
                styleBubble(hd);
                String mk = markAt(p);
                hd.mark.setText(mk);
                hd.mark.setVisibility(mk.isEmpty() ? View.GONE : View.VISIBLE);
                v = convert;
            } else {
                TextView chip;
                if (convert == null) {
                    FrameLayout wrap = new FrameLayout(ChatActivity.this);
                    wrap.setPadding(Ui.dp(24), Ui.dp(14), Ui.dp(24), Ui.dp(10));
                    chip = Ui.text(ChatActivity.this, 13, Ui.CHIP_TEXT, true);
                    chip.setGravity(Gravity.CENTER);
                    chip.setBackground(Ui.round(Ui.CHIP, 14));
                    chip.setPadding(Ui.dp(14), Ui.dp(6), Ui.dp(14), Ui.dp(6));
                    wrap.addView(chip, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
                    convert = wrap;
                } else chip = (TextView) ((FrameLayout) convert).getChildAt(0);
                String mk = type == 2 ? "" : markAt(p);
                chip.setText((type == 2 ? "Fim do livro · você leu tudo! 🎉" : items[p].substring(1)) + (mk.isEmpty() ? "" : "\n" + mk));
                v = convert;
            }
            if (p >= animateFrom) {
                animateFrom = p + 1;
                v.setAlpha(0);
                v.setTranslationY(Ui.dp(18));
                v.setPivotX(0);
                v.setScaleX(0.96f);
                v.setScaleY(0.96f);
                v.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setDuration(280)
                        .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            } else if (v.getAlpha() < 1 && v.animate() != null && p < animateFrom - 1) {
                v.animate().cancel();
                v.setAlpha(1);
                v.setTranslationY(0);
                v.setScaleX(1);
                v.setScaleY(1);
            }
            return v;
        }
    }
}
