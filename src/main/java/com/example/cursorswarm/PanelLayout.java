package com.example.cursorswarm;

/** Layout compartilhado das interfaces flutuantes (px da textura 96x56). */
public final class PanelLayout {
    public static final float K = 1f / 84f;   // 1 px = 1/84 bloco -> painel com ~1,1 bloco de largura

    public static float[] slotPos(int mode, int i) {
        if (i == 9) return new float[]{85, 28};
        if (mode == 0) return new float[]{13 + 18 * (i % 3), 10 + 18 * (i / 3)};
        if (mode == 1) return new float[]{31 + 18 * (i % 2), 19 + 18 * (i / 2)};
        return i == 0 ? new float[]{31, 10} : new float[]{31, 45};
    }
    private PanelLayout() {}
}
