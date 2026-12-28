-- Atomically move a failing task to DEAD only if status is RUNNING and owner + attempts match.
-- KEYS[1] = task:{id}
-- KEYS[2] = tasks:status:RUNNING
-- KEYS[3] = tasks:status:DEAD
-- KEYS[4] = queue:processing:{workerId}
-- KEYS[5] = queue:dead
-- ARGV[1] = id
-- ARGV[2] = workerId
-- ARGV[3] = expectedAttempts
-- ARGV[4] = errorMessage
-- ARGV[5] = nowMs
local vals = redis.call('HMGET', KEYS[1], 'status', 'owner', 'attempts')
if vals[1] ~= 'RUNNING' or vals[2] ~= ARGV[2] or tonumber(vals[3]) ~= tonumber(ARGV[3]) then
    return 0
end

redis.call('HSET', KEYS[1],
    'status', 'DEAD',
    'error', ARGV[4],
    'updatedAt', ARGV[5]
)
redis.call('SREM', KEYS[2], ARGV[1])
redis.call('SADD', KEYS[3], ARGV[1])
redis.call('LREM', KEYS[4], 1, ARGV[1])
redis.call('RPUSH', KEYS[5], ARGV[1])
return 1
