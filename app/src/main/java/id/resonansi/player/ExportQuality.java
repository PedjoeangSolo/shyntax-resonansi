package id.resonansi.player;

enum ExportQuality {
    HD("720p", 720, 4_000_000),
    FULL_HD("1080p", 1080, 8_000_000);

    final String label;
    final int shortSide;
    final int videoBitrate;

    ExportQuality(String label, int shortSide, int videoBitrate) {
        this.label = label;
        this.shortSide = shortSide;
        this.videoBitrate = videoBitrate;
    }

    int pixels(int hdPixels) {
        return hdPixels * shortSide / 720;
    }

    double estimatedMegabytes(long durationMs) {
        return durationMs * (videoBitrate + 128_000.0) / 8_000_000_000.0;
    }
}
