package edu.hitsz.server.versus;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.server.protocol.Message;

/**
 * 两人的对战房间：负责分数转发、双方阵亡后结算、再战协商。
 */
public final class MatchRoom {

    private final ClientSession player1;
    private final ClientSession player2;
    private final String difficulty;
    private final int[] scores = new int[2];
    private final boolean[] dead = {false, false};

    private boolean finished;
    private boolean dissolved;
    private boolean rematch1;
    private boolean rematch2;

    MatchRoom(ClientSession player1, ClientSession player2, String difficulty) {
        this.player1 = player1;
        this.player2 = player2;
        this.difficulty = difficulty;
    }

    void start() {
        player1.setRoom(this);
        player2.setRoom(this);
        player1.send(startMessage(1, player2.getName()));
        player2.send(startMessage(2, player1.getName()));
    }

    private Message startMessage(int playerId, String opponentName) {
        Message message = Message.of(Message.START);
        message.playerId = playerId;
        message.opponentName = opponentName;
        message.difficulty = difficulty;
        return message;
    }

    synchronized void onScore(ClientSession sender, int score) {
        int index = indexOf(sender);
        if (index < 0 || finished || dissolved || dead[index]) {
            return;
        }
        scores[index] = Math.max(scores[index], Math.max(0, score));
        Message message = Message.of(Message.OPPONENT_SCORE);
        message.playerId = index + 1;
        message.score = scores[index];
        other(sender).send(message);
    }

    synchronized void onDead(ClientSession sender, int score) {
        int index = indexOf(sender);
        if (index < 0 || finished || dissolved || dead[index]) {
            return;
        }
        scores[index] = Math.max(0, score);
        dead[index] = true;
        if (dead[0] && dead[1]) {
            finished = true;
            broadcast(endMessage());
        } else {
            Message message = Message.of(Message.OPPONENT_DEAD);
            message.playerId = index + 1;
            message.score = scores[index];
            other(sender).send(message);
        }
    }

    private Message endMessage() {
        Message message = Message.of(Message.END);
        List<Message.PlayerScore> list = new ArrayList<>(2);
        list.add(new Message.PlayerScore(1, player1.getName(), scores[0], dead[0]));
        list.add(new Message.PlayerScore(2, player2.getName(), scores[1], dead[1]));
        message.scores = list;
        if (scores[0] == scores[1]) {
            message.winnerId = -1;
        } else {
            message.winnerId = scores[0] > scores[1] ? 1 : 2;
        }
        return message;
    }

    synchronized void onRematch(ClientSession sender) {
        if (!finished || dissolved) {
            return;
        }
        if (sender == player1) {
            rematch1 = true;
        } else if (sender == player2) {
            rematch2 = true;
        } else {
            return;
        }
        if (rematch1 && rematch2) {
            scores[0] = 0;
            scores[1] = 0;
            dead[0] = false;
            dead[1] = false;
            rematch1 = false;
            rematch2 = false;
            finished = false;
            broadcast(Message.of(Message.RESTART));
        } else {
            sender.send(Message.of(Message.REMATCH_WAIT));
        }
    }

    synchronized void onLeave(ClientSession sender) {
        if (dissolved) {
            return;
        }
        dissolved = true;
        finished = true;
        ClientSession opponent = other(sender);
        if (opponent != null && !opponent.isClosed()) {
            opponent.send(Message.of(Message.OPPONENT_LEFT));
        }
        player1.setRoom(null);
        player2.setRoom(null);
    }

    private void broadcast(Message message) {
        player1.send(message);
        player2.send(message);
    }

    private ClientSession other(ClientSession sender) {
        return sender == player1 ? player2 : player1;
    }

    private int indexOf(ClientSession sender) {
        if (sender == player1) {
            return 0;
        }
        if (sender == player2) {
            return 1;
        }
        return -1;
    }
}
