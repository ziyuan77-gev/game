package com.game.common;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-asset sound effects: short PCM tones synthesised on demand and cached as
 * audio clips. Audio failures are intentionally silent - the games remain fully
 * playable on machines without a mixer.
 */
public final class SoundFx {

    private static final float SAMPLE_RATE = 44_100f;
    private static final Map<String, Clip> CLIPS = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_PLAYED = new ConcurrentHashMap<>();
    private static final Map<String, Long> MIN_GAP_MS = Map.of(
            "wall", 70L,
            "brick", 28L,
            "strong", 50L,
            "paddle", 35L,
            "shoot", 55L,
            "laser", 70L,
            "hit", 120L);

    private SoundFx() {
    }

    public static void play(String name) {
        try {
            long now = System.currentTimeMillis();
            Long gap = MIN_GAP_MS.get(name);
            if (gap != null) {
                Long last = LAST_PLAYED.get(name);
                if (last != null && now - last < gap) {
                    return;
                }
                LAST_PLAYED.put(name, now);
            }

            Clip clip = CLIPS.get(name);
            if (clip == null) {
                byte[] pcm = synthesise(name);
                if (pcm == null) {
                    return;
                }
                AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
                clip = AudioSystem.getClip();
                clip.open(format, pcm, 0, pcm.length);
                CLIPS.put(name, clip);
            }
            clip.stop();
            clip.setFramePosition(0);
            clip.start();
        } catch (Throwable ignored) {
            // No audio device / unsupported mixer: keep the game silent.
        }
    }

    private static byte[] synthesise(String name) {
        return switch (name) {
            case "start" -> sequence(new double[]{523.25, 659.25}, 70, 0.15, 1.3);
            case "eat" -> sequence(new double[]{880.0, 1318.5}, 55, 0.20, 2.2);
            case "lose" -> sequence(new double[]{392.0, 329.63, 261.63, 174.61}, 120, 0.18, 1.6);
            case "record" -> sequence(new double[]{523.25, 659.25, 783.99, 1046.5}, 100, 0.18, 1.4);
            case "paddle" -> sequence(new double[]{320.0, 392.0}, 30, 0.15, 3.0);
            case "wall" -> sequence(new double[]{220.0}, 26, 0.07, 3.0);
            case "brick" -> sequence(new double[]{740.0, 987.77}, 26, 0.12, 3.2);
            case "strong" -> sequence(new double[]{523.25}, 38, 0.11, 2.6);
            case "power" -> sequence(new double[]{523.25, 659.25, 783.99, 1046.5}, 62, 0.16, 2.0);
            case "level" -> sequence(new double[]{523.25, 659.25, 783.99, 1046.5, 1318.5}, 85, 0.18, 1.4);
            case "launch" -> sequence(new double[]{300.0, 600.0}, 55, 0.14, 2.4);
            case "click" -> sequence(new double[]{660.0}, 22, 0.10, 3.4);
            case "move" -> sequence(new double[]{240.0}, 18, 0.06, 3.2);
            case "rotate" -> sequence(new double[]{560.0, 720.0}, 22, 0.09, 3.2);
            case "place" -> sequence(new double[]{330.0}, 30, 0.12, 2.8);
            case "clear" -> sequence(new double[]{523.25, 659.25, 783.99}, 55, 0.16, 2.2);
            case "flip" -> sequence(new double[]{480.0, 640.0}, 24, 0.09, 3.0);
            case "match" -> sequence(new double[]{659.25, 880.0}, 55, 0.15, 2.2);
            case "flag" -> sequence(new double[]{740.0}, 25, 0.09, 3.0);
            case "win" -> sequence(new double[]{523.25, 659.25, 783.99, 1046.5, 1318.5}, 95, 0.18, 1.35);
            case "bomb" -> sequence(new double[]{220.0, 160.0, 110.0}, 90, 0.16, 1.4);
            case "bump" -> sequence(new double[]{180.0}, 35, 0.09, 2.8);
            case "shoot" -> sequence(new double[]{1046.5}, 24, 0.07, 3.4);
            case "laser" -> sequence(new double[]{880.0, 1318.5}, 30, 0.08, 3.0);
            case "explode" -> sequence(new double[]{150.0, 110.0, 80.0}, 70, 0.18, 1.5);
            case "flap" -> sequence(new double[]{380.0, 560.0}, 26, 0.10, 2.8);
            case "point" -> sequence(new double[]{880.0, 1174.7}, 45, 0.13, 2.6);
            case "hit" -> sequence(new double[]{140.0}, 55, 0.15, 1.8);
            case "coin" -> sequence(new double[]{1046.5, 1318.5}, 45, 0.13, 2.6);
            case "simon0" -> sequence(new double[]{261.63}, 230, 0.17, 1.4);
            case "simon1" -> sequence(new double[]{329.63}, 230, 0.17, 1.4);
            case "simon2" -> sequence(new double[]{392.00}, 230, 0.17, 1.4);
            case "simon3" -> sequence(new double[]{523.25}, 230, 0.17, 1.4);
            case "wrong" -> sequence(new double[]{196.0, 130.81}, 130, 0.17, 1.5);
            case "complete" -> sequence(new double[]{523.25, 659.25, 783.99, 1046.5}, 100, 0.18, 1.35);
            default -> null;
        };
    }

    private static byte[] sequence(double[] frequencies, int noteMillis, double volume, double decay) {
        int samplesPerNote = Math.round(SAMPLE_RATE * noteMillis / 1000f);
        byte[] out = new byte[samplesPerNote * frequencies.length * 2];
        int index = 0;
        for (double frequency : frequencies) {
            for (int i = 0; i < samplesPerNote; i++) {
                double time = i / SAMPLE_RATE;
                double attack = Math.min(1.0, i / (SAMPLE_RATE * 0.006));
                double fade = Math.pow(1.0 - (double) i / samplesPerNote, decay);
                double wave = Math.sin(2 * Math.PI * frequency * time)
                        + 0.24 * Math.sin(4 * Math.PI * frequency * time)
                        + 0.08 * Math.sin(6 * Math.PI * frequency * time);
                double sample = wave * attack * fade * volume / 1.32;
                sample = Math.max(-1.0, Math.min(1.0, sample));
                short value = (short) Math.round(sample * Short.MAX_VALUE);
                out[index++] = (byte) (value & 0xff);
                out[index++] = (byte) ((value >> 8) & 0xff);
            }
        }
        return out;
    }
}
