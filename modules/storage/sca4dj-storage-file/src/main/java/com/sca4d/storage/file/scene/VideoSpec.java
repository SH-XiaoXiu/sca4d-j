package com.sca4d.storage.file.scene;

/** 客户端转码视频的目标规格：长边、码率和时长上限。服务端不探测这三项，只靠客户端处理保证。 */
public class VideoSpec {

    private final int bitrateKbps;

    private final int maxDurationSeconds;

    private final int maxLongEdge;

    /**
     * 创建视频目标规格。
     *
     * @param maxLongEdge 视频长边的目标像素数，必须为正数
     * @param bitrateKbps 转码的目标码率，单位 kbps，必须为正数
     * @param maxDurationSeconds 视频时长上限，单位秒，必须为正数；超过的视频客户端应当拒绝
     * @throws IllegalArgumentException 任一参数不是正数时抛出
     */
    public VideoSpec(int maxLongEdge, int bitrateKbps, int maxDurationSeconds) {
        if (maxLongEdge <= 0 || bitrateKbps <= 0 || maxDurationSeconds <= 0) {
            throw new IllegalArgumentException("视频长边、码率和时长上限必须为正数");
        }
        this.maxLongEdge = maxLongEdge;
        this.bitrateKbps = bitrateKbps;
        this.maxDurationSeconds = maxDurationSeconds;
    }

    /** @return 视频长边的目标像素数 */
    public int maxLongEdge() {
        return maxLongEdge;
    }

    /** @return 转码的目标码率，单位 kbps */
    public int bitrateKbps() {
        return bitrateKbps;
    }

    /** @return 视频时长上限，单位秒 */
    public int maxDurationSeconds() {
        return maxDurationSeconds;
    }
}
