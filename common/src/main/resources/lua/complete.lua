-- Atomically mark a task COMPLETED only if status is RUNNING and owner + attempts match.
-- KEYS[1] = task:{id}
-- KEYS[2] = tasks:status:RUNNING
-- KEYS[3] = tasks:status:COMPLETED
-- KEYS[4] = queue:processing:{workerId}
-- ARGV[1] = id
-- ARGV[2] = workerId
-- ARGV[3] = expectedAttempts
-- ARGV[4] = nowMs
local vals = redis.call('HMGET', KEYS[1], 'status', 'owner', 'attempts')
if vals[1] ~= 'RUNNING' or vals[2] ~= ARGV[2] or tonumber(vals[3]) ~= tonumber(ARGV[3]) then
    return 0
end

redis.call('HSET', KEYS[1],
    'status', 'COMPLETED',
    'error', '',
    'updatedAt', ARGV[4]
)
redis.call('SREM', KEYS[2], ARGV[1])
redis.call('SADD', KEYS[3], ARGV[1])
redis.call('LREM', KEYS[4], 1, ARGV[1])
return 1
