-- Atomically claim a PENDING task for a worker, incrementing attempts and setting RUNNING.
-- KEYS[1] = task:{id}
-- KEYS[2] = tasks:status:PENDING
-- KEYS[3] = tasks:status:RUNNING
-- ARGV[1] = id
-- ARGV[2] = workerId
-- ARGV[3] = nowMs
local status = redis.call('HGET', KEYS[1], 'status')
if status ~= 'PENDING' then
    return -1
end

local attempts = redis.call('HINCRBY', KEYS[1], 'attempts', 1)
redis.call('HSET', KEYS[1],
    'status', 'RUNNING',
    'owner', ARGV[2],
    'updatedAt', ARGV[3]
)
redis.call('SREM', KEYS[2], ARGV[1])
redis.call('SADD', KEYS[3], ARGV[1])
return attempts
