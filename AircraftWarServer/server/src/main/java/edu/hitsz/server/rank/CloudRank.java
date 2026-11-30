package edu.hitsz.server.rank;

/**
 * 云端排行榜记录，字段与 Android 端上传/拉取的 JSON 保持一致。
 */
public class CloudRank {

    public long id;
    public String name;
    public int score;
    public String time;
    public String difficulty;

    public CloudRank() {
    }

    public CloudRank(String name, int score, String time, String difficulty) {
        this.name = name;
        this.score = score;
        this.time = time;
        this.difficulty = difficulty;
    }
}
