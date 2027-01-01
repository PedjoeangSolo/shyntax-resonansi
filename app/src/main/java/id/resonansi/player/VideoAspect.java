package id.resonansi.player;

enum VideoAspect {
    PORTRAIT("9:16", 720, 1280),
    SQUARE("1:1", 720, 720),
    LANDSCAPE("16:9", 1280, 720);

    final String label;
    final int width;
    final int height;

    VideoAspect(String label, int width, int height) {
        this.label = label;
        this.width = width;
        this.height = height;
    }

    float scaleToFit(int availableWidth, int availableHeight) {
        return Math.min(availableWidth / (float) width, availableHeight / (float) height);
    }
}
