package id.resonansi.player;

final class Spectrum {
    private static final int SIZE = PcmWindow.SIZE;
    private static final int BITS = Integer.numberOfTrailingZeros(SIZE);
    private final double[] real = new double[SIZE];
    private final double[] imaginary = new double[SIZE];
    private final double[] window = new double[SIZE];
    private final double[] cosine = new double[SIZE / 2];
    private final double[] sine = new double[SIZE / 2];

    Spectrum() {
        for (int i = 0; i < SIZE; i++) {
            window[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (SIZE - 1));
        }
        for (int i = 0; i < SIZE / 2; i++) {
            cosine[i] = Math.cos(-2 * Math.PI * i / SIZE);
            sine[i] = Math.sin(-2 * Math.PI * i / SIZE);
        }
    }

    void measure(float[] samples, int sampleRate, float[] bands) {
        for (int i = 0; i < SIZE; i++) {
            int index = Integer.reverse(i) >>> (Integer.SIZE - BITS);
            real[index] = samples[i] * window[i];
            imaginary[index] = 0;
        }
        for (int length = 2; length <= SIZE; length *= 2) {
            int half = length / 2;
            for (int start = 0; start < SIZE; start += length) {
                for (int offset = 0; offset < half; offset++) {
                    int angle = offset * SIZE / length;
                    int left = start + offset;
                    int right = left + half;
                    double re = real[right] * cosine[angle] - imaginary[right] * sine[angle];
                    double im = real[right] * sine[angle] + imaginary[right] * cosine[angle];
                    real[right] = real[left] - re;
                    imaginary[right] = imaginary[left] - im;
                    real[left] += re;
                    imaginary[left] += im;
                }
            }
        }

        double highest = Math.min(16000, sampleRate / 2.0);
        for (int i = 0; i < bands.length; i++) {
            double lower = 50 * Math.pow(highest / 50, i / (double) bands.length);
            double upper = 50 * Math.pow(highest / 50, (i + 1.0) / bands.length);
            int first = Math.max(1, (int) Math.round(lower * SIZE / sampleRate));
            int last = Math.min(SIZE / 2, Math.max(first, (int) Math.ceil(upper * SIZE / sampleRate) - 1));
            double peak = 0;
            for (int bin = first; bin <= last; bin++) {
                peak = Math.max(peak, Math.hypot(real[bin], imaginary[bin]) * 4 / SIZE);
            }
            double decibels = 20 * Math.log10(Math.max(peak, 0.000001));
            bands[i] = (float) Math.max(0, Math.min(1, (decibels + 65) / 65));
        }
    }
}
