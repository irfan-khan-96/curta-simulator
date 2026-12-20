package curta.ui;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Mechanical sounds of the machine, synthesised at start-up (struck-metal partials plus a short
 * noise transient) and mixed in a background thread into one audio line, so many clicks can
 * overlap with low latency. If no audio device is available the class stays silent.
 */
public final class Sounds {

    public enum Sound {
        /** ratchet tooth of the crank */
        TICK,
        /** a number wheel stepping (tens-carry) */
        CARRY,
        /** the crank reaching its stop at the end of a turn */
        CLUNK,
        /** slider or carriage detent */
        DETENT,
        /** carriage lifted */
        LIFT,
        /** carriage dropped into its niche */
        DROP,
        /** crank pulled up */
        PULL,
        /** crank pushed down */
        PUSH,
        /** clearing lever passing a wheel */
        SWEEP,
        /** clearing lever snapping into a stop */
        SNAP,
        /** reversing lever */
        SWITCH
    }

    private static final float RATE = 44_100f;
    private static final int VARIANTS = 4;
    private static final int BLOCK = 256;

    private static final Sounds INSTANCE = new Sounds();

    public static Sounds get() {
        return INSTANCE;
    }

    private final Map<Sound, float[][]> bank = new EnumMap<>(Sound.class);
    private final ConcurrentLinkedQueue<Voice> incoming = new ConcurrentLinkedQueue<>();
    private final Random random = new Random();
    private volatile boolean enabled = true;
    private volatile float volume = 0.8f;
    private volatile boolean available;
    private Thread thread;

    private static final class Voice {
        final float[] samples;
        final float gain;
        int position;
        int delay;

        Voice(float[] samples, float gain, int delay) {
            this.samples = samples;
            this.gain = gain;
            this.delay = delay;
        }
    }

    private Sounds() {
        Random r = new Random(1948);
        for (Sound s : Sound.values()) {
            float[][] variants = new float[VARIANTS][];
            for (int v = 0; v < VARIANTS; v++) {
                variants[v] = synthesise(s, r, 1 + (r.nextDouble() - 0.5) * 0.06);
            }
            bank.put(s, variants);
        }
    }

    /** Opens the audio line and starts the mixer thread; safe to call more than once. */
    public synchronized void start() {
        if (thread != null) {
            return;
        }
        thread = new Thread(this::run, "curta-sound");
        thread.setDaemon(true);
        thread.start();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setVolume(float volume) {
        this.volume = Math.max(0, Math.min(1, volume));
    }

    public void play(Sound sound) {
        play(sound, 1f, 0);
    }

    public void play(Sound sound, float gain) {
        play(sound, gain, 0);
    }

    /** @param delayMillis start the sound this many milliseconds later (for staggered carries) */
    public void play(Sound sound, float gain, int delayMillis) {
        if (!enabled || !available || incoming.size() > 64) {
            return;
        }
        float[][] variants = bank.get(sound);
        float[] samples = variants[random.nextInt(variants.length)];
        incoming.add(new Voice(samples, gain, (int) (delayMillis * RATE / 1000)));
    }

    // ------------------------------------------------------------------ mixer

    private void run() {
        AudioFormat format = new AudioFormat(RATE, 16, 1, true, false);
        SourceDataLine line;
        try {
            line = AudioSystem.getSourceDataLine(format);
            line.open(format, BLOCK * 2 * 6);
            line.start();
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            available = false;
            return;
        }
        available = true;
        List<Voice> active = new ArrayList<>();
        float[] mix = new float[BLOCK];
        byte[] out = new byte[BLOCK * 2];
        while (!Thread.currentThread().isInterrupted()) {
            Voice v;
            while ((v = incoming.poll()) != null) {
                active.add(v);
            }
            java.util.Arrays.fill(mix, 0f);
            for (Iterator<Voice> it = active.iterator(); it.hasNext(); ) {
                Voice voice = it.next();
                for (int i = 0; i < BLOCK; i++) {
                    if (voice.delay > 0) {
                        voice.delay--;
                        continue;
                    }
                    if (voice.position >= voice.samples.length) {
                        break;
                    }
                    mix[i] += voice.samples[voice.position++] * voice.gain;
                }
                if (voice.position >= voice.samples.length) {
                    it.remove();
                }
            }
            float vol = volume;
            for (int i = 0; i < BLOCK; i++) {
                float x = mix[i] * vol;
                x = (float) Math.tanh(x * 1.2); // soft limiter
                int s = (int) (x * 32_000);
                out[2 * i] = (byte) s;
                out[2 * i + 1] = (byte) (s >> 8);
            }
            line.write(out, 0, out.length);
        }
        line.close();
    }

    // ------------------------------------------------------------------ synthesis

    private record Partial(double freq, double decay, double amp) {
    }

    private static float[] synthesise(Sound sound, Random r, double detune) {
        return switch (sound) {
            case TICK -> strike(r, detune, 0.045, 0.30, 0.0012, 0.6,
                    new Partial(3100, 0.006, 0.6), new Partial(5200, 0.004, 0.4), new Partial(7900, 0.003, 0.25));
            case CARRY -> strike(r, detune, 0.040, 0.20, 0.0010, 0.5,
                    new Partial(2300, 0.007, 0.6), new Partial(4300, 0.005, 0.35));
            case CLUNK -> layer(
                    strike(r, detune, 0.18, 0.75, 0.0030, 0.35,
                            new Partial(380, 0.030, 0.9), new Partial(930, 0.020, 0.6), new Partial(1850, 0.012, 0.35)),
                    strike(r, detune, 0.05, 0.35, 0.0010, 0.6, new Partial(3600, 0.005, 0.5)), 0);
            case DETENT -> strike(r, detune, 0.04, 0.28, 0.0009, 0.55,
                    new Partial(2700, 0.005, 0.6), new Partial(4700, 0.004, 0.3));
            case LIFT -> layer(
                    strike(r, detune, 0.10, 0.45, 0.0020, 0.4, new Partial(520, 0.020, 0.8), new Partial(1400, 0.012, 0.4)),
                    scrape(r, 0.09, 0.12), 0.01);
            case DROP -> strike(r, detune, 0.20, 0.85, 0.0025, 0.4,
                    new Partial(240, 0.045, 1.0), new Partial(690, 0.028, 0.6), new Partial(1600, 0.014, 0.3));
            case PULL -> layer(
                    strike(r, detune, 0.08, 0.40, 0.0012, 0.5, new Partial(1500, 0.015, 0.7), new Partial(2900, 0.008, 0.4)),
                    strike(r, detune * 1.12, 0.08, 0.35, 0.0012, 0.5, new Partial(1900, 0.012, 0.6)), 0.018);
            case PUSH -> layer(
                    strike(r, detune, 0.10, 0.45, 0.0015, 0.45, new Partial(900, 0.020, 0.8), new Partial(2100, 0.010, 0.4)),
                    strike(r, detune * 0.9, 0.06, 0.30, 0.0010, 0.5, new Partial(1300, 0.010, 0.5)), 0.014);
            case SWEEP -> strike(r, detune, 0.035, 0.22, 0.0008, 0.5,
                    new Partial(3500, 0.004, 0.6), new Partial(6100, 0.003, 0.3));
            case SNAP -> strike(r, detune, 0.09, 0.55, 0.0012, 0.45,
                    new Partial(1150, 0.014, 0.7), new Partial(2650, 0.009, 0.5), new Partial(4400, 0.005, 0.3));
            case SWITCH -> layer(
                    strike(r, detune, 0.05, 0.38, 0.0010, 0.5, new Partial(2050, 0.007, 0.6), new Partial(3300, 0.005, 0.4)),
                    strike(r, detune, 0.05, 0.30, 0.0010, 0.5, new Partial(2400, 0.006, 0.5)), 0.022);
        };
    }

    /** A struck metal part: decaying inharmonic partials plus a short filtered noise transient. */
    private static float[] strike(Random r, double detune, double seconds, double level,
                                  double noiseDecay, double noiseLevel, Partial... partials) {
        int n = (int) (seconds * RATE);
        float[] out = new float[n];
        double[] phase = new double[partials.length];
        for (int i = 0; i < phase.length; i++) {
            phase[i] = r.nextDouble() * Math.PI * 2;
        }
        double lp = 0;
        for (int i = 0; i < n; i++) {
            double t = i / RATE;
            double s = 0;
            for (int k = 0; k < partials.length; k++) {
                Partial p = partials[k];
                s += p.amp() * Math.exp(-t / p.decay()) * Math.sin(2 * Math.PI * p.freq() * detune * t + phase[k]);
            }
            double noise = r.nextDouble() * 2 - 1;
            lp += 0.55 * (noise - lp);
            s += noiseLevel * Math.exp(-t / noiseDecay) * (noise - lp * 0.6);
            double attack = Math.min(1, i / (RATE * 0.0004));
            double fade = Math.min(1, (n - i) / (RATE * 0.004));
            out[i] = (float) (level * s * attack * fade);
        }
        return out;
    }

    /** Low rubbing noise, as of the carriage sliding on its shaft. */
    private static float[] scrape(Random r, double seconds, double level) {
        int n = (int) (seconds * RATE);
        float[] out = new float[n];
        double lp = 0;
        double lp2 = 0;
        for (int i = 0; i < n; i++) {
            double noise = r.nextDouble() * 2 - 1;
            lp += 0.08 * (noise - lp);
            lp2 += 0.08 * (lp - lp2);
            double env = Math.sin(Math.PI * i / n);
            out[i] = (float) (level * 4 * lp2 * env);
        }
        return out;
    }

    private static float[] layer(float[] a, float[] b, double offsetSeconds) {
        int offset = (int) (offsetSeconds * RATE);
        float[] out = new float[Math.max(a.length, b.length + offset)];
        for (int i = 0; i < a.length; i++) {
            out[i] += a[i];
        }
        for (int i = 0; i < b.length; i++) {
            out[i + offset] += b[i];
        }
        return out;
    }
}
