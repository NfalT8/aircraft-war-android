package edu.hitsz.server.protocol;

import java.util.List;

/**
 * 联机对战报文。TCP 上一次发送一行 JSON，接收端按行切分。
 * 字段按消息类型按需填充，未使用的字段保持默认值。
 */
public final class Message {

    public static final String JOIN = "JOIN";
    public static final String WAITING = "WAITING";
    public static final String START = "START";
    public static final String SCORE = "SCORE";
    public static final String OPPONENT_SCORE = "OPPONENT_SCORE";
    public static final String DEAD = "DEAD";
    public static final String OPPONENT_DEAD = "OPPONENT_DEAD";
    public static final String END = "END";
    public static final String QUIT = "QUIT";
    public static final String OPPONENT_LEFT = "OPPONENT_LEFT";
    public static final String REMATCH = "REMATCH";
    public static final String REMATCH_WAIT = "REMATCH_WAIT";
    public static final String RESTART = "RESTART";
    public static final String ERROR = "ERROR";

    public String type;
    public String name;
    public String difficulty;
    public int playerId;
    public String opponentName;
    public int score;
    public int winnerId;
    public String message;
    public List<PlayerScore> scores;

    public Message() {
    }

    public Message(String type) {
        this.type = type;
    }

    public static Message of(String type) {
        return new Message(type);
    }

    public static final class PlayerScore {
        public int playerId;
        public String name;
        public int score;
        public boolean dead;

        public PlayerScore() {
        }

        public PlayerScore(int playerId, String name, int score, boolean dead) {
            this.playerId = playerId;
            this.name = name;
            this.score = score;
            this.dead = dead;
        }
    }
}
