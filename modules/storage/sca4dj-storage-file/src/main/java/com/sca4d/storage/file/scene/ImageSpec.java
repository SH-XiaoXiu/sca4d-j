package com.sca4d.storage.file.scene;

/** 客户端压缩图片的目标规格：长边和重新编码质量。服务端不核对这两项，只靠客户端处理保证。 */
public class ImageSpec {

    private final int maxLongEdge;

    private final int quality;

    /**
     * 创建图片目标规格。
     *
     * @param maxLongEdge 图片长边的目标像素数，必须为正数
     * @param quality 重新编码的质量百分比，1 到 100
     * @throws IllegalArgumentException 长边不是正数，或质量不在 1 到 100 之间时抛出
     */
    public ImageSpec(int maxLongEdge, int quality) {
        if (maxLongEdge <= 0 || quality < 1 || quality > 100) {
            throw new IllegalArgumentException("图片长边必须为正数，质量必须在 1 到 100 之间");
        }
        this.maxLongEdge = maxLongEdge;
        this.quality = quality;
    }

    /** @return 图片长边的目标像素数 */
    public int maxLongEdge() {
        return maxLongEdge;
    }

    /** @return 重新编码的质量百分比，1 到 100 */
    public int quality() {
        return quality;
    }
}
