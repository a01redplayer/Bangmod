package com.bangmod.client;

import java.util.Random;

/**
 * Plain-Java generator for the manga-style ink burst used by Bang's impact
 * (a ragged core with tapering spikes, thin streaks and flung droplets, like an inked splatter).
 * No Minecraft code here, so it can be previewed outside the game.
 */
public final class InkShapes {

    private InkShapes() {}

    private record Spike(double angle, double length, double width, double wobblePhase) {}
    private record Drop(double x, double y, double radialSize, double sideSize, double angle) {}

    /** Returns ink coverage from 0 to 1 for a size x size image (row-major, [y][x]). */
    public static float[][] burst(int size, long seed) {
        Random rnd = new Random(seed);

        Spike[] spikes = new Spike[20];
        for (int i = 0; i < spikes.length; i++) {
            double angle = (i + rnd.nextDouble() * 0.8) / spikes.length * Math.PI * 2.0;
            double len = 0.3 + Math.pow(rnd.nextDouble(), 0.6) * 0.68;
            double width = 0.018 + Math.pow(rnd.nextDouble(), 1.5) * 0.06;
            spikes[i] = new Spike(angle, len, width, rnd.nextDouble() * Math.PI * 2.0);
        }

        Spike[] streaks = new Spike[22];
        for (int i = 0; i < streaks.length; i++) {
            streaks[i] = new Spike(rnd.nextDouble() * Math.PI * 2.0, 0.45 + rnd.nextDouble() * 0.52,
                    0.005 + rnd.nextDouble() * 0.007, rnd.nextDouble() * Math.PI * 2.0);
        }

        Drop[] drops = new Drop[70];
        for (int i = 0; i < drops.length; i++) {
            Spike near = spikes[rnd.nextInt(spikes.length)];
            double angle = near.angle + (rnd.nextDouble() - 0.5) * 0.35;
            double r = 0.35 + rnd.nextDouble() * 0.6;
            double s = (0.04 - r * 0.028) * (0.35 + rnd.nextDouble() * 0.65);
            drops[i] = new Drop(Math.cos(angle) * r, Math.sin(angle) * r, s * 1.8, s, angle);
        }

        double[] coreWobble = {rnd.nextDouble() * 6.28, rnd.nextDouble() * 6.28, rnd.nextDouble() * 6.28};

        float[][] out = new float[size][size];
        int ss = 3; // 3x3 supersampling for smooth edges
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                int hits = 0;
                for (int sy = 0; sy < ss; sy++) {
                    for (int sx = 0; sx < ss; sx++) {
                        double x = (px + (sx + 0.5) / ss) / size * 2.0 - 1.0;
                        double y = (py + (sy + 0.5) / ss) / size * 2.0 - 1.0;
                        if (inked(x, y, spikes, streaks, drops, coreWobble)) hits++;
                    }
                }
                out[py][px] = hits / (float) (ss * ss);
            }
        }
        return out;
    }

    private static boolean inked(double x, double y, Spike[] spikes, Spike[] streaks, Drop[] drops, double[] cw) {
        double r = Math.sqrt(x * x + y * y);
        if (r > 1.0) return false;
        double t = Math.atan2(y, x);

        // Ragged core
        double core = 0.12 * (1.0 + 0.22 * Math.sin(3 * t + cw[0]) + 0.14 * Math.sin(7 * t + cw[1]) + 0.08 * Math.sin(13 * t + cw[2]));
        if (r < core) return true;

        for (Spike s : spikes) {
            if (inSpike(x, y, s, 1.15)) return true;
        }
        for (Spike s : streaks) {
            if (inSpike(x, y, s, 0.2)) return true;
        }
        for (Drop d : drops) {
            double dx = x - d.x, dy = y - d.y;
            double c = Math.cos(d.angle), sn = Math.sin(d.angle);
            double along = dx * c + dy * sn, side = -dx * sn + dy * c;
            double e = (along * along) / (d.radialSize * d.radialSize) + (side * side) / (d.sideSize * d.sideSize);
            if (e < 1.0) return true;
        }
        return false;
    }

    /** A tapering wedge from the centre outward, with a slight wobble. */
    private static boolean inSpike(double x, double y, Spike s, double taperPower) {
        double c = Math.cos(s.angle), sn = Math.sin(s.angle);
        double along = x * c + y * sn;
        if (along <= 0.05 || along >= s.length) return false;
        double side = -x * sn + y * c;
        side += 0.012 * Math.sin(along * 14.0 + s.wobblePhase);
        double k = along / s.length;
        double half = s.width * Math.pow(1.0 - k, taperPower) * (0.55 + 0.45 * Math.min(1.0, along / 0.25));
        return Math.abs(side) < half;
    }
}
