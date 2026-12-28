-- Atomically move due delayed tasks from queue:delayed to queue:pending.
-- KEYS[1] = queue:delayed
-- KEYS[2] = queue:pending
-- KEYS[3] = tasks:status:RETRY_WAIT
-- KEYS[4] = tasks:status:PENDING
-- ARGV[1] = nowMs
-- ARGV[2] = batchSize
local dueIds = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, tonumber(ARGV[2]))
local moved = 0

for _, id in ipairs(dueIds) do
    if redis.call('ZREM', KEYS[1], id) == 1 then
        local taskKey = 'task:' .. id
        local status = redis.call('HGET', taskKey, 'status')
        if status == 'RETRY_WAIT' then
            redis.call('HSET', taskKey,
                'status', 'PENDING',
                'updatedAt', ARGV[1]
            )
            redis.call('SREM', KEYS[3], id)
            redis.call('SADD', KEYS[4], id)
            redis.call('RPUSH', KEYS[2], id)
            moved = moved + 1
        end
    end
end

return moved
