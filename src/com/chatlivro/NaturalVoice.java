package com.chatlivro;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Natural-sounding narration with a local neural voice (Piper, run by sherpa-onnx).
 * Text is synthesized sentence by sentence on one thread and played on another, so the
 * next sentence is ready while the current one plays. Word highlight follows the audio clock.
 */
final class NaturalVoice {
    static final class V {
        final String key, label, repo, onnx;
        final int mb;

        V(String key, String label, String repo, String onnx, int mb) {
            this.key = key;
            this.label = label;
            this.repo = repo;
            this.onnx = onnx;
            this.mb = mb;
        }
    }

    static final V[] VOICES = {
            new V("faber", "Faber (recomendada)", "csukuangfj/vits-piper-pt_BR-faber-medium", "pt_BR-faber-medium.onnx", 61),
            new V("cadu", "Cadu (leve e rápida)", "csukuangfj/vits-piper-pt_BR-cadu-medium-int8", "pt_BR-cadu-medium.onnx", 18),
            new V("dii", "Dii (alta qualidade)", "csukuangfj/vits-piper-pt_BR-dii-high", "pt_BR-dii-high.onnx", 61),
            new V("miro", "Miro (alta qualidade)", "csukuangfj/vits-piper-pt_BR-miro-high", "pt_BR-miro-high.onnx", 61),
            new V("jeff", "Jeff", "csukuangfj/vits-piper-pt_BR-jeff-medium", "pt_BR-jeff-medium.onnx", 61),
    };

    interface Listener {
        void onStart(String id);

        void onRange(String id, int start, int end);

        void onDone(String id);
    }

    // ------------------------------------------------------------ files and download

    static File dir(Context c, V v) {
        return new File(new File(c.getFilesDir(), "voices"), v.key);
    }

    static boolean ready(Context c, V v) {
        return new File(dir(c, v), ".ok").exists();
    }

    static V byKey(String key) {
        for (V v : VOICES) if (v.key.equals(key)) return v;
        return null;
    }

    /** The chosen natural voice, or null when the Android voice is in use. */
    static V selected(Context c) {
        if (!Ui.prefs(c).getBoolean("natural", false)) return null;
        V v = byKey(Ui.prefs(c).getString("naturalVoice", "faber"));
        return v != null && ready(c, v) ? v : null;
    }

    interface Progress {
        void update(long done, long total, String error, boolean finished);
    }

    static volatile boolean downloading, cancel;

    static void download(final Context ctx, final V v, final Progress p) {
        if (downloading) return;
        downloading = true;
        cancel = false;
        final Handler h = new Handler(Looper.getMainLooper());
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try {
                    fetchAll(c, v, h, p);
                } catch (Exception e) {
                    err = cancel ? "Download cancelado" : "Falha no download: " + e.getMessage();
                }
                downloading = false;
                final String fe = err;
                h.post(new Runnable() {
                    public void run() {
                        p.update(0, 0, fe, true);
                    }
                });
            }
        }, "voice-download").start();
    }

    private static void fetchAll(Context c, V v, Handler h, final Progress p) throws Exception {
        // list the voice's files on Hugging Face, keep only what Portuguese needs
        String listing = new String(get("https://huggingface.co/api/models/" + v.repo + "/tree/main?recursive=true"), "UTF-8");
        JSONArray a = new JSONArray(listing);
        ArrayList<String> want = new ArrayList<String>();
        long total = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject f = a.getJSONObject(i);
            if (!"file".equals(f.optString("type"))) continue;
            String path = f.getString("path");
            boolean keep;
            if (path.startsWith("espeak-ng-data/")) {
                String base = path.substring(path.lastIndexOf('/') + 1);
                keep = !path.startsWith("espeak-ng-data/voices/") && (!base.endsWith("_dict") || base.equals("pt_dict"));
            } else keep = path.equals(v.onnx) || path.equals("tokens.txt");
            if (keep) {
                want.add(path);
                total += f.optLong("size");
            }
        }
        if (!want.contains(v.onnx)) throw new Exception("arquivos da voz não encontrados");
        // the big model first (progress moves right away), then the ~140 small files, 6 at a time
        want.remove(v.onnx);
        want.add(0, v.onnx);
        final File d = dir(c, v);
        d.mkdirs();
        new File(d, ".ok").delete();
        final long ftotal = total;
        final java.util.concurrent.atomic.AtomicLong done = new java.util.concurrent.atomic.AtomicLong();
        final java.util.concurrent.atomic.AtomicLong lastPost = new java.util.concurrent.atomic.AtomicLong();
        final Handler fh = h;
        final Runnable tick = new Runnable() {
            public void run() {
                long now = System.currentTimeMillis();
                if (now - lastPost.get() < 250) return;
                lastPost.set(now);
                final long fd = done.get();
                fh.post(new Runnable() {
                    public void run() {
                        p.update(fd, ftotal, null, false);
                    }
                });
            }
        };
        fetchFile(v, d, want.get(0), done, tick);
        final java.util.List<String> rest = java.util.Collections.synchronizedList(new ArrayList<String>(want.subList(1, want.size())));
        final Exception[] failed = new Exception[1];
        Thread[] workers = new Thread[6];
        for (int i = 0; i < workers.length; i++) {
            workers[i] = new Thread(new Runnable() {
                public void run() {
                    while (failed[0] == null && !cancel) {
                        String path;
                        synchronized (rest) {
                            if (rest.isEmpty()) return;
                            path = rest.remove(0);
                        }
                        try {
                            fetchFile(v, d, path, done, tick);
                        } catch (Exception e) {
                            failed[0] = e;
                        }
                    }
                }
            });
            workers[i].start();
        }
        for (Thread t : workers) t.join();
        if (cancel) throw new Exception("cancelado");
        if (failed[0] != null) throw failed[0];
        new File(d, ".ok").createNewFile();
    }

    private static void fetchFile(V v, File d, String path, java.util.concurrent.atomic.AtomicLong done, Runnable tick)
            throws Exception {
        File out = new File(d, path);
        out.getParentFile().mkdirs();
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            long got = 0;
            try {
                HttpURLConnection con = open("https://huggingface.co/" + v.repo + "/resolve/main/" + encodePath(path));
                InputStream in = con.getInputStream();
                File part = new File(out.getPath() + ".part");
                FileOutputStream o = new FileOutputStream(part);
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancel) {
                        o.close();
                        in.close();
                        throw new Exception("cancelado");
                    }
                    o.write(buf, 0, n);
                    got += n;
                    done.addAndGet(n);
                    tick.run();
                }
                o.close();
                in.close();
                con.disconnect();
                if (!part.renameTo(out)) throw new Exception("não foi possível salvar " + path);
                return;
            } catch (Exception e) {
                done.addAndGet(-got);
                if (cancel) throw e;
                last = e;
            }
        }
        throw last;
    }

    private static String encodePath(String path) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String seg : path.split("/")) {
            if (sb.length() > 0) sb.append('/');
            sb.append(URLEncoder.encode(seg, "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setInstanceFollowRedirects(true);
        con.setConnectTimeout(20000);
        con.setReadTimeout(60000);
        int code = con.getResponseCode();
        if (code != 200) throw new Exception("HTTP " + code);
        return con;
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection con = open(url);
        InputStream in = con.getInputStream();
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1 << 14];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    static void delete(Context c, V v) {
        deleteTree(dir(c, v));
    }

    private static void deleteTree(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteTree(x);
        f.delete();
    }

    // ------------------------------------------------------------ engine

    private static final class Item {
        String text, id;
        int offset, silenceMs;
        boolean first, last;
        int epoch;
    }

    private static final class Clip {
        Item item;
        short[] pcm;
        int[] wordStart, wordEnd; // char offsets in the item's text
        int[] wordAt;             // sample where each word starts
    }

    private final Listener listener;
    private OfflineTts tts;
    private int sampleRate;
    private volatile float speed = 1f;
    private volatile int epoch;
    private volatile boolean alive = true;
    // AudioTrack is touched only by the play thread: pausing/flushing it from the UI thread while the
    // play thread is inside write() can crash in native code. stop() just asks for a flush.
    private volatile boolean flushReq;
    private final LinkedBlockingQueue<Item> todo = new LinkedBlockingQueue<Item>();
    private final LinkedBlockingQueue<Clip> ready = new LinkedBlockingQueue<Clip>(2);
    private AudioTrack track;
    private final Thread synth, play;

    /** Loads the voice (takes a second or two); call off the UI thread. */
    NaturalVoice(Context c, V v, Listener l) {
        listener = l;
        File d = dir(c, v);
        OfflineTtsConfig cfg = new OfflineTtsConfig();
        cfg.model.vits.model = new File(d, v.onnx).getPath();
        cfg.model.vits.tokens = new File(d, "tokens.txt").getPath();
        cfg.model.vits.dataDir = new File(d, "espeak-ng-data").getPath();
        cfg.model.vits.noiseScale = 0.667f;
        cfg.model.vits.noiseScaleW = 0.8f;
        cfg.model.vits.lengthScale = 1f;
        cfg.model.numThreads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        tts = new OfflineTts(cfg);
        sampleRate = tts.sampleRate();
        int min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, sampleRate / 5 * 2), AudioTrack.MODE_STREAM);
        synth = new Thread(new Runnable() {
            public void run() {
                synthLoop();
            }
        }, "voice-synth");
        play = new Thread(new Runnable() {
            public void run() {
                playLoop();
            }
        }, "voice-play");
        synth.start();
        play.start();
    }

    void setRate(float r) {
        speed = Math.max(0.5f, Math.min(2.5f, r));
    }

    /** Queues text; flush drops whatever was queued or playing. Long text is split into sentences. */
    void speak(String text, boolean flush, String id) {
        if (flush) stop();
        int e = epoch;
        ArrayList<int[]> parts = sentences(text);
        for (int i = 0; i < parts.size(); i++) {
            Item it = new Item();
            it.text = text.substring(parts.get(i)[0], parts.get(i)[1]);
            it.offset = parts.get(i)[0];
            it.id = id;
            it.first = i == 0;
            it.last = i == parts.size() - 1;
            it.epoch = e;
            todo.add(it);
        }
    }

    void silence(int ms) {
        Item it = new Item();
        it.silenceMs = ms;
        it.epoch = epoch;
        todo.add(it);
    }

    void stop() {
        epoch++;
        todo.clear();
        ready.clear();
        flushReq = true;
    }

    void shutdown() {
        alive = false;
        stop();
        synth.interrupt();
        play.interrupt();
    }

    /** Sentence spans [start, end) so audio starts quickly even for long paragraphs. */
    private static ArrayList<int[]> sentences(String t) {
        ArrayList<int[]> r = new ArrayList<int[]>();
        int start = 0, n = t.length();
        for (int i = 0; i < n; i++) {
            char ch = t.charAt(i);
            boolean end = (ch == '.' || ch == '!' || ch == '?' || ch == '…' || ch == ';' || ch == ':')
                    && (i + 1 >= n || Character.isWhitespace(t.charAt(i + 1)));
            if ((end && i + 1 - start >= 25) || i - start > 300 && ch == ',') {
                r.add(new int[]{start, i + 1});
                start = i + 1;
                while (start < n && Character.isWhitespace(t.charAt(start))) start++;
                i = start - 1;
            }
        }
        if (start < n) r.add(new int[]{start, n});
        if (r.isEmpty()) r.add(new int[]{0, n});
        return r;
    }

    private void synthLoop() {
        while (alive) {
            Item it;
            try {
                it = todo.take();
            } catch (InterruptedException e) {
                break;
            }
            if (it.epoch != epoch) continue;
            Clip c = new Clip();
            c.item = it;
            if (it.silenceMs > 0) {
                c.pcm = new short[sampleRate * it.silenceMs / 1000];
            } else {
                String speakable = it.text.trim();
                boolean hasWord = false;
                for (int k = 0; k < speakable.length() && !hasWord; k++)
                    hasWord = Character.isLetterOrDigit(speakable.charAt(k));
                if (!hasWord) speakable = ""; // e.g. "* * *": nothing to say, and the engine dislikes it
                GeneratedAudio g = null;
                if (speakable.length() > 0) {
                    try {
                        synchronized (this) {
                            if (tts != null) g = tts.generate(speakable, 0, speed);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                float[] s = g == null ? new float[0] : g.samples;
                c.pcm = new short[s.length];
                for (int i = 0; i < s.length; i++) c.pcm[i] = (short) Math.max(-32768, Math.min(32767, s[i] * 32767f));
                timeWords(c);
            }
            if (it.epoch != epoch) continue;
            try {
                while (alive && it.epoch == epoch && !ready.offer(c, 100, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                }
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    /**
     * Word timing for the highlight. The clip is cut into phrases at punctuation; each phrase
     * boundary is snapped to a real pause found in the audio, and words inside a phrase are
     * spread by length. Snapping keeps errors from piling up over long sentences.
     */
    private void timeWords(Clip c) {
        String t = c.item.text;
        ArrayList<int[]> w = new ArrayList<int[]>();
        int i = 0, n = t.length();
        while (i < n) {
            while (i < n && Character.isWhitespace(t.charAt(i))) i++;
            int s = i;
            while (i < n && !Character.isWhitespace(t.charAt(i))) i++;
            if (i > s) w.add(new int[]{s, i});
        }
        int nw = w.size();
        c.wordStart = new int[nw];
        c.wordEnd = new int[nw];
        c.wordAt = new int[nw];
        if (nw == 0) return;
        double[] weight = new double[nw];
        boolean[] breakAfter = new boolean[nw];
        for (int k = 0; k < nw; k++) {
            c.wordStart[k] = w.get(k)[0];
            c.wordEnd[k] = w.get(k)[1];
            String word = t.substring(c.wordStart[k], c.wordEnd[k]);
            weight[k] = 1.0 + word.replaceAll("[^\\p{L}\\p{N}]", "").length();
            char last = word.charAt(word.length() - 1);
            breakAfter[k] = k < nw - 1 && ",;:.!?…—".indexOf(last) >= 0;
        }
        // speech region: skip silence at both ends
        short[] pcm = c.pcm;
        int win = Math.max(1, sampleRate / 100); // 10 ms
        int nwin = pcm.length / win;
        boolean[] quiet = new boolean[nwin];
        for (int k = 0; k < nwin; k++) {
            long e = 0;
            for (int j = k * win; j < (k + 1) * win; j++) e += pcm[j] * pcm[j];
            quiet[k] = Math.sqrt(e / (double) win) < 600;
        }
        int first = 0, last = nwin - 1;
        while (first < nwin && quiet[first]) first++;
        while (last > first && quiet[last]) last--;
        if (first >= last) {
            first = 0;
            last = Math.max(0, nwin - 1);
        }
        // pauses inside speech (>= 70 ms), as centres in samples
        ArrayList<int[]> gaps = new ArrayList<int[]>();
        int k0 = -1;
        for (int k = first; k <= last; k++) {
            if (quiet[k] && k0 < 0) k0 = k;
            if (!quiet[k] && k0 >= 0) {
                if (k - k0 >= 7) gaps.add(new int[]{k0 * win, k * win});
                k0 = -1;
            }
        }
        // phrases between punctuation; boundaries snapped to the nearest free pause
        ArrayList<Integer> phraseStartWord = new ArrayList<Integer>();
        phraseStartWord.add(0);
        for (int k = 0; k < nw; k++) if (breakAfter[k]) phraseStartWord.add(k + 1);
        double total = 0;
        for (double x : weight) total += x;
        int s0 = first * win, s1 = (last + 1) * win, span = Math.max(1, s1 - s0);
        int np = phraseStartWord.size();
        int[] bStart = new int[np + 1]; // sample where each phrase starts; bStart[np] = end
        bStart[0] = s0;
        bStart[np] = s1;
        boolean[] used = new boolean[gaps.size()];
        double acc = 0;
        int wi = 0;
        for (int p = 1; p < np; p++) {
            while (wi < phraseStartWord.get(p)) acc += weight[wi++];
            int expected = s0 + (int) (span * acc / total);
            int best = -1, bestDist = span / 4;
            for (int g = 0; g < gaps.size(); g++) {
                if (used[g]) continue;
                int centre = (gaps.get(g)[0] + gaps.get(g)[1]) / 2;
                int d = Math.abs(centre - expected);
                if (d < bestDist && gaps.get(g)[1] > bStart[p - 1]) {
                    bestDist = d;
                    best = g;
                }
            }
            if (best >= 0) {
                used[best] = true;
                bStart[p] = gaps.get(best)[1]; // phrase starts where the pause ends
            } else bStart[p] = Math.max(bStart[p - 1], expected);
        }
        for (int p = 0; p < np; p++) {
            int from = phraseStartWord.get(p), to = p + 1 < np ? phraseStartWord.get(p + 1) : nw;
            double sum = 0;
            for (int k = from; k < to; k++) sum += weight[k];
            int a0 = bStart[p];
            int len = Math.max(0, (p + 1 < np ? gapStartBefore(gaps, used, bStart[p + 1]) : bStart[np]) - a0);
            double run = 0;
            for (int k = from; k < to; k++) {
                c.wordAt[k] = a0 + (int) (len * (run / Math.max(1e-6, sum)));
                run += weight[k];
            }
        }
    }

    /** End of the speech before a phrase boundary: the start of the pause that ends at b, if any. */
    private static int gapStartBefore(ArrayList<int[]> gaps, boolean[] used, int b) {
        for (int g = 0; g < gaps.size(); g++) if (used[g] && gaps.get(g)[1] == b) return gaps.get(g)[0];
        return b;
    }

    private void playLoop() {
        final Handler h = new Handler(Looper.getMainLooper());
        track.play();
        while (alive) {
            final Clip c;
            if (flushReq) {
                flushReq = false;
                try {
                    track.pause();
                    track.flush();
                } catch (Exception ignored) {
                }
            }
            try {
                c = ready.poll(50, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                break;
            }
            if (c == null) continue;
            final Item it = c.item;
            if (it.epoch != epoch) continue;
            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) track.play();
            if (it.first && it.id != null) post(h, 0, it, -1, -1);
            int base = track.getPlaybackHeadPosition();
            int written = 0, word = -1;
            int step = sampleRate / 20; // 50 ms
            while (written < c.pcm.length && it.epoch == epoch && alive) {
                int n = Math.min(step, c.pcm.length - written);
                int w = track.write(c.pcm, written, n);
                if (w <= 0) break;
                written += w;
                if (c.wordAt != null && it.id != null) {
                    int playedNow = track.getPlaybackHeadPosition() - base;
                    int k = word;
                    while (k + 1 < c.wordAt.length && c.wordAt[k + 1] <= playedNow) k++;
                    if (k != word && k >= 0) {
                        word = k;
                        post(h, 1, it, it.offset + c.wordStart[k], it.offset + c.wordEnd[k]);
                    }
                }
            }
            if (it.epoch != epoch) continue;
            // let the buffer drain, keeping the highlight moving
            int end = base + written;
            while (alive && it.epoch == epoch && track.getPlaybackHeadPosition() < end
                    && track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                if (ready.peek() != null) break; // next clip queued: keep streaming without a gap
                try {
                    Thread.sleep(40);
                } catch (InterruptedException e) {
                    return;
                }
                if (c.wordAt != null && it.id != null) {
                    int playedNow = track.getPlaybackHeadPosition() - base;
                    int k = word;
                    while (k + 1 < c.wordAt.length && c.wordAt[k + 1] <= playedNow) k++;
                    if (k != word && k >= 0) {
                        word = k;
                        post(h, 1, it, it.offset + c.wordStart[k], it.offset + c.wordEnd[k]);
                    }
                }
            }
            if (it.last && it.id != null && it.epoch == epoch) post(h, 2, it, -1, -1);
        }
        try {
            track.stop();
            track.release();
        } catch (Exception ignored) {
        }
        synchronized (this) {
            if (tts != null) tts.release();
            tts = null;
        }
    }

    private void post(Handler h, final int kind, final Item it, final int s, final int e) {
        h.post(new Runnable() {
            public void run() {
                if (it.epoch != epoch) return;
                if (kind == 0) listener.onStart(it.id);
                else if (kind == 1) listener.onRange(it.id, s, e);
                else listener.onDone(it.id);
            }
        });
    }
}
