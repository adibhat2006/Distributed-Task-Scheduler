-- Atomically save task hash, register in PENDING status set, and push to pending queue.
-- KEYS[1] = task:{id}
-- KEYS[2] = tasks:status:PENDING
-- KEYS[3] = queue:pending
-- ARGV[1..10] = id, type, payload, status, attempts, maxAttempts, owner, error, createdAt, updatedAt
redis.call('HSET', KEYS[1],
    'id', ARGV[1],
    'type', ARGV[2],
    'payload', ARGV[3],
    'status', ARGV[4],
    'attempts', ARGV[5],
    'maxAttempts', ARGV[6],
    'owner', ARGV[7],
    'error', ARGV[8],
    'createdAt', ARGV[9],
    'updatedAt', ARGV[10]
)
redis.call('SADD', KEYS[2], ARGV[1])
redis.call('RPUSH', KEYS[3], ARGV[1])
return 1
