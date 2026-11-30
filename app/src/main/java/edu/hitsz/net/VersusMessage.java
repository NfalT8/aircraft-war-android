package edu.hitsz.net;

import java.util.List;

/**
 * 联机对战报文，字段与服务端 edu.hitsz.server.protocol.Message 保持一致。
 * TCP 上一行一个 JSON。
 */
public final class VersusMessage {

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

    public VersusMessage() {
    }

    public static VersusMessage of(String type) {
        VersusMessage message = new VersusMessage();
        message.type = type;
        return message;
    }

    public static final class PlayerScore {
        public int playerId;
        public String name;
        public int score;
        public boolean dead;

        public PlayerScore() {
        }
    }
}
