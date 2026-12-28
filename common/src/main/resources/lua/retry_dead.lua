-- Atomically retry a DEAD task: resets attempts to 0 and moves back to PENDING.
-- KEYS[1] = task:{id}
-- KEYS[2] = tasks:status:DEAD
-- KEYS[3] = tasks:status:PENDING
-- KEYS[4] = queue:dead
-- KEYS[5] = queue:pending
-- ARGV[1] = id
-- ARGV[2] = nowMs
if redis.call('EXISTS', KEYS[1]) == 0 then
    return -1
end

local status = redis.call('HGET', KEYS[1], 'status')
if status ~= 'DEAD' then
    return 0
end

redis.call('HSET', KEYS[1],
    'status', 'PENDING',
    'attempts', '0',
    'owner', '',
    'error', '',
    'updatedAt', ARGV[2]
)
redis.call('SREM', KEYS[2], ARGV[1])
redis.call('SADD', KEYS[3], ARGV[1])
redis.call('LREM', KEYS[4], 0, ARGV[1])
redis.call('RPUSH', KEYS[5], ARGV[1])
return 1
