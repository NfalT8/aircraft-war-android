package edu.hitsz.net;

/**
 * 云端排行榜 JSON 传输对象，字段与服务端 CloudRank 一致。
 */
public final class CloudRankDto {

    public long id;
    public String name;
    public int score;
    public String time;
    public String difficulty;
}
