package edu.hitsz.server.rank;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 云端排行榜的 SQLite 存储。写操作与查询都加锁，保证单连接线程安全。
 */
public final class RankStore implements AutoCloseable {

    private final Connection connection;

    public RankStore(String dbPath) throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS cloud_rank ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT NOT NULL,"
                    + "score INTEGER NOT NULL,"
                    + "time TEXT NOT NULL,"
                    + "difficulty TEXT NOT NULL)");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_cloud_rank_diff_score "
                    + "ON cloud_rank(difficulty, score DESC)");
        }
    }

    public synchronized long insert(CloudRank rank) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO cloud_rank(name, score, time, difficulty) VALUES(?, ?, ?, ?)")) {
            statement.setString(1, rank.name);
            statement.setInt(2, rank.score);
            statement.setString(3, rank.time);
            statement.setString(4, rank.difficulty);
            statement.executeUpdate();
        }
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT last_insert_rowid()")) {
            return resultSet.next() ? resultSet.getLong(1) : -1L;
        }
    }

    public synchronized List<CloudRank> queryTop(String difficulty, int limit) throws SQLException {
        List<CloudRank> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, name, score, time, difficulty FROM cloud_rank "
                        + "WHERE difficulty = ? ORDER BY score DESC, id ASC LIMIT ?")) {
            statement.setString(1, difficulty);
            statement.setInt(2, limit);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    CloudRank rank = new CloudRank();
                    rank.id = resultSet.getLong("id");
                    rank.name = resultSet.getString("name");
                    rank.score = resultSet.getInt("score");
                    rank.time = resultSet.getString("time");
                    rank.difficulty = resultSet.getString("difficulty");
                    result.add(rank);
                }
            }
        }
        return result;
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // 关闭失败无需处理
        }
    }
}
