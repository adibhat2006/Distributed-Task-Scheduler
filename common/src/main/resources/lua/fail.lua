-- Atomically handle task failure if status is RUNNING and owner + attempts match.
-- Moves to RETRY_WAIT (queue:delayed) when attempts < maxAttempts, or DEAD (queue:dead) otherwise.
-- KEYS[1] = task:{id}
-- KEYS[2] = tasks:status:RUNNING
-- KEYS[3] = tasks:status:RETRY_WAIT
-- KEYS[4] = tasks:status:DEAD
-- KEYS[5] = queue:processing:{workerId}
-- KEYS[6] = queue:delayed
-- KEYS[7] = queue:dead
-- ARGV[1] = id
-- ARGV[2] = workerId
-- ARGV[3] = expectedAttempts
-- ARGV[4] = errorMessage
-- ARGV[5] = dueAtMs
-- ARGV[6] = nowMs
local vals = redis.call('HMGET', KEYS[1], 'status', 'owner', 'attempts', 'maxAttempts')
if vals[1] ~= 'RUNNING' or vals[2] ~= ARGV[2] or tonumber(vals[3]) ~= tonumber(ARGV[3]) then
    return 0
end

local attempts = tonumber(vals[3])
local maxAttempts = tonumber(vals[4])

redis.call('SREM', KEYS[2], ARGV[1])
redis.call('LREM', KEYS[5], 1, ARGV[1])

if attempts >= maxAttempts then
    redis.call('HSET', KEYS[1],
        'status', 'DEAD',
        'error', ARGV[4],
        'updatedAt', ARGV[6]
    )
    redis.call('SADD', KEYS[4], ARGV[1])
    redis.call('RPUSH', KEYS[7], ARGV[1])
    return 2
else
    redis.call('HSET', KEYS[1],
        'status', 'RETRY_WAIT',
        'error', ARGV[4],
        'updatedAt', ARGV[6]
    )
    redis.call('SADD', KEYS[3], ARGV[1])
    redis.call('ZADD', KEYS[6], ARGV[5], ARGV[1])
    return 1
end
