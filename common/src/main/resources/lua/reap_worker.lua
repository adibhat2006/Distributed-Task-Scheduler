-- Atomically recover tasks held by a dead worker whose heartbeat key has expired.
-- Handles both RUNNING tasks owned by the worker and PENDING IDs that were never claimed.
-- KEYS[1] = worker:{workerId}
-- KEYS[2] = queue:processing:{workerId}
-- KEYS[3] = workers
-- KEYS[4] = queue:pending
-- KEYS[5] = queue:dead
-- KEYS[6] = tasks:status:PENDING
-- KEYS[7] = tasks:status:RUNNING
-- KEYS[8] = tasks:status:DEAD
-- ARGV[1] = workerId
-- ARGV[2] = nowMs
if redis.call('EXISTS', KEYS[1]) == 1 then
    return 0
end

local ids = redis.call('LRANGE', KEYS[2], 0, -1)
local recovered = 0

for _, id in ipairs(ids) do
    local taskKey = 'task:' .. id
    local vals = redis.call('HMGET', taskKey, 'status', 'attempts', 'maxAttempts', 'owner')
    local status = vals[1]
    local attempts = tonumber(vals[2] or '0')
    local maxAttempts = tonumber(vals[3] or '5')
    local owner = vals[4]

    if status == 'PENDING' then
        redis.call('HSET', taskKey, 'owner', '', 'updatedAt', ARGV[2])
        redis.call('SADD', KEYS[6], id)
        redis.call('RPUSH', KEYS[4], id)
        recovered = recovered + 1
    elseif status == 'RUNNING' and owner == ARGV[1] then
        redis.call('SREM', KEYS[7], id)
        if attempts >= maxAttempts then
            redis.call('HSET', taskKey,
                'status', 'DEAD',
                'owner', '',
                'error', 'Worker crashed and maxAttempts reached',
                'updatedAt', ARGV[2]
            )
            redis.call('SADD', KEYS[8], id)
            redis.call('RPUSH', KEYS[5], id)
        else
            redis.call('HSET', taskKey,
                'status', 'PENDING',
                'owner', '',
                'updatedAt', ARGV[2]
            )
            redis.call('SADD', KEYS[6], id)
            redis.call('RPUSH', KEYS[4], id)
        end
        recovered = recovered + 1
    end
end

redis.call('DEL', KEYS[2])
redis.call('SREM', KEYS[3], ARGV[1])
return recovered
