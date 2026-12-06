package com.banking.platform.messaging.kafka;

import io.lettuce.core.RedisClient;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SetArgs;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.async.RedisAsyncCommands;
import io.lettuce.core.api.reactive.RedisReactiveCommands;
import io.lettuce.core.api.sync.RedisCommands;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;

/**
 * Demonstrates Lettuce Sync, Async, and Reactive APIs plus distributed locks, TTL, Pub/Sub, and Streams.
 */
public class LettuceOperationsFacade implements AutoCloseable {

    private static final String UNLOCK_LUA =
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end";

    private final RedisClient client;
    private final StatefulRedisConnection<String, String> connection;

    public LettuceOperationsFacade(String redisUri) {
        this.client = RedisClient.create(redisUri);
        this.connection = client.connect();
    }

    public RedisCommands<String, String> sync() { return connection.sync(); }
    public RedisAsyncCommands<String, String> async() { return connection.async(); }
    public RedisReactiveCommands<String, String> reactive() { return connection.reactive(); }

    public void setWithTtlSync(String key, String value, Duration ttl) {
        sync().setex(key, ttl.toSeconds(), value);
    }

    public CompletionStage<String> getAsync(String key) {
        return async().get(key);
    }

    public String getReactiveBlocking(String key) {
        return reactive().get(key).block();
    }

    public boolean tryAcquireLock(String lockKey, String ownerToken, Duration ttl) {
        String res = sync().set(lockKey, ownerToken, SetArgs.Builder.nx().px(ttl.toMillis()));
        return "OK".equalsIgnoreCase(res);
    }

    public boolean releaseLock(String lockKey, String ownerToken) {
        Long deleted = sync().eval(UNLOCK_LUA, ScriptOutputType.INTEGER, new String[]{lockKey}, ownerToken);
        return deleted != null && deleted > 0;
    }

    public String appendStreamEvent(String streamKey, Map<String, String> fields) {
        return sync().xadd(streamKey, fields);
    }

    public List<StreamMessage<String, String>> readStreamFromStart(String streamKey) {
        return sync().xread(XReadArgs.StreamOffset.from(streamKey, "0-0"));
    }

    public long publish(String channel, String message) {
        return sync().publish(channel, message);
    }

    @Override
    public void close() {
        connection.close();
        client.shutdown();
    }
}
