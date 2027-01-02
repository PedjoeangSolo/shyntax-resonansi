package id.resonansi.player;

enum ExportQuality {
    HD("720p · 30fps", 720, 4_000_000, 30),
    FULL_HD("1080p · 30fps", 1080, 8_000_000, 30),
    HD_60("720p · 60fps", 720, 6_000_000, 60),
    FULL_HD_60("1080p · 60fps", 1080, 12_000_000, 60);

    final String label;
    final int shortSide;
    final int videoBitrate;
    final int fps;

    ExportQuality(String label, int shortSide, int videoBitrate, int fps) {
        this.label = label;
        this.shortSide = shortSide;
        this.videoBitrate = videoBitrate;
        this.fps = fps;
    }

    int pixels(int hdPixels) {
        return hdPixels * shortSide / 720;
    }

    double estimatedMegabytes(long durationMs) {
        return durationMs * (videoBitrate + 128_000.0) / 8_000_000_000.0;
    }
}
