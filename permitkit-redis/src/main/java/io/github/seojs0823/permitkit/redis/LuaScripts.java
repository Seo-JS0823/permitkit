package io.github.seojs0823.permitkit.redis;

/**
 * Redis 안에서 실행하는 판정 스크립트.
 *
 * <p>알고리즘 함수는 거부하면 기다릴 시간만, 허용하면 0과 저장 함수를 돌려준다.
 */
final class LuaScripts {

    private static final String PROLOGUE = """
            local now = tonumber(ARGV[1])
            if not now then
                local time = redis.call('TIME')
                now = time[1] * 1000000 + time[2]
            end
            """;

    private static final String FIXED_WINDOW = """
            local function fixedWindow(key, permits, period)
                local saved = redis.call('HMGET', key, 'start', 'used')
                local start = tonumber(saved[1]) or now
                local used = tonumber(saved[2]) or 0

                if now >= start + period then
                    start = now
                    used = 0
                end
                if used >= permits then
                    return start + period - now
                end

                return 0, function()
                    redis.call('HSET', key, 'start', start, 'used', used + 1)
                    if used == 0 then
                        redis.call('PEXPIRE', key, math.ceil(period / 1000))
                    end
                end
            end
            """;

    private static final String TOKEN_BUCKET = """
            local function tokenBucket(key, permits, period, burst)
                local function timeToFill(count)
                    return math.ceil(count * period / permits)
                end

                local saved = redis.call('HMGET', key, 'tokens', 'refilledAt')
                local tokens = math.min(tonumber(saved[1]) or burst, burst)
                local refilledAt = tonumber(saved[2]) or now

                if now > refilledAt then
                    local newTokens = math.floor((now - refilledAt) * permits / period)
                    if tokens + newTokens >= burst then
                        tokens = burst
                        refilledAt = now
                    else
                        tokens = tokens + newTokens
                        refilledAt = refilledAt + timeToFill(newTokens)
                    end
                end
                if tokens < 1 then
                    return refilledAt + timeToFill(1) - now
                end

                return 0, function()
                    tokens = tokens - 1
                    redis.call('HSET', key, 'tokens', tokens, 'refilledAt', refilledAt)
                    local fullAt = refilledAt + timeToFill(burst - tokens)
                    redis.call('PEXPIRE', key, math.ceil((fullAt - now) / 1000))
                end
            end
            """;

    private static final String SLIDING_WINDOW_LOG = """
            local function slidingWindowLog(key, permits, period)
                redis.call('ZREMRANGEBYSCORE', key, '-inf', now - period)

                local count = redis.call('ZCARD', key)
                if count >= permits then
                    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
                    return tonumber(oldest[2]) + period - now
                end

                return 0, function()
                    local member = string.format('%.0f:%d', now, count)
                    redis.call('ZADD', key, now, member)
                    redis.call('PEXPIRE', key, math.ceil(period / 1000))
                end
            end
            """;

    private static final String LEAKY_BUCKET = """
            local function leakyBucket(key, permits, period)
                local nextAllowedAt = tonumber(redis.call('GET', key)) or now
                if now < nextAllowedAt then
                    return nextAllowedAt - now
                end

                return 0, function()
                    local interval = math.ceil(period / permits)
                    redis.call('SET', key, string.format('%.0f', now + interval),
                            'PX', math.ceil(interval / 1000))
                end
            end
            """;

    private static final String DECIDE_ALL = """
            local algorithms = {
                FIXED_WINDOW = fixedWindow,
                TOKEN_BUCKET = tokenBucket,
                SLIDING_WINDOW_LOG = slidingWindowLog,
                LEAKY_BUCKET = leakyBucket
            }
            local longestWait = 0
            local saves = {}

            for i, key in ipairs(KEYS) do
                local decide = algorithms[ARGV[i * 4 - 2]]
                local permits = tonumber(ARGV[i * 4 - 1])
                local period = tonumber(ARGV[i * 4])
                local burst = tonumber(ARGV[i * 4 + 1])

                local wait, save = decide(key, permits, period, burst)
                if save then
                    table.insert(saves, save)
                else
                    longestWait = math.max(longestWait, wait)
                end
            end
            
            if #saves < #KEYS then
            	return {0, longestWait}
            end

            for _, save in ipairs(saves) do
            	save()
            end
            
            return {1, 0}
            """;

    /** 모든 한도를 한 번에 판정한다. 하나라도 거부하면 아무것도 소비하지 않는다. */
    static final String DECIDE = PROLOGUE
            + FIXED_WINDOW + TOKEN_BUCKET + SLIDING_WINDOW_LOG + LEAKY_BUCKET
            + DECIDE_ALL;

    private LuaScripts() {}
}