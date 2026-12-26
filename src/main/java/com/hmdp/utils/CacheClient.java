package com.hmdp.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@Slf4j
@Component
public class CacheClient {

    private final StringRedisTemplate stringRedisTemplate;

    public CacheClient(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * 将任意 Java 对象序列化为 JSON 并写入 Redis，同时设置物理过期时间（TTL）
     *
     * @param key      缓存 Key
     * @param value    要缓存的对象
     * @param time     过期时间
     * @param timeUnit 时间单位
     */
    public void set(String key, Object value, long time, TimeUnit timeUnit) {
        // 写入redis
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, timeUnit);
    }

    /**
     * 将任意 Java 对象封装逻辑过期时间后写入 Redis（不设置物理 TTL，用于缓存预热或热点数据重建）
     *
     * @param key      缓存 Key
     * @param value    要缓存的对象
     * @param time     逻辑过期时间
     * @param timeUnit 时间单位
     */
    public void setWithLogicExpire(String key, Object value, long time, TimeUnit timeUnit) {
        // 设置逻辑过期
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(timeUnit.toSeconds(time)));
        // 写入redis
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));
    }

    /**
     * 根据指定 Key 查询缓存并反序列化为指定类型（使用空值缓存解决缓存穿透问题）
     *
     * @param prefixKey     缓存 Key 前缀
     * @param id            业务主键 ID
     * @param type          返回值类型 Class 对象
     * @param dbFallback    缓存未命中时的数据库查询逻辑
     * @param cacheDataTime 正常数据的缓存过期时间
     * @param cacheNullTime 空值的缓存过期时间
     * @param timeUnit      过期时间单位
     * @param <R>           返回值泛型
     * @param <ID>          主键 ID 泛型
     * @return 查询到的业务对象，若数据库不存在则返回 null
     */
    public <R, ID> R queryWithPassThrough(String prefixKey, ID id, Class<R> type, Function<ID, R> dbFallback, long cacheDataTime, long cacheNullTime, TimeUnit timeUnit) {
        // 1. 从redis中获取缓存
        String key = prefixKey + id;
        String json = stringRedisTemplate.opsForValue().get(key);

        // 2. 存在，直接返回
        if (StrUtil.isNotBlank(json)) {
            return JSONUtil.toBean(json, type);
        }

        // 判断命中的是否为空值
        if (json != null) {
            return null;
        }

        //3. 不存在，查询数据库
        R r = dbFallback.apply(id);

        // 4. 不存在，写入空值，预防缓存穿透
        if (r == null) {
            // 将空值写入redis
            this.set(key, "", cacheNullTime, timeUnit);
            return null;
        }

        // 5. 存在，写入redis
        this.set(key, r, cacheDataTime, timeUnit);

        return r;
    }

    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);

    /**
     * 根据指定 Key 查询缓存并反序列化为指定类型（使用逻辑过期 + 异步重建解决热点 Key 缓存击穿问题）
     *
     * @param prefixKey     缓存 Key 前缀
     * @param prefixLockKey 互斥锁 Key 前缀
     * @param id            业务主键 ID
     * @param type          返回值类型 Class 对象
     * @param dbFallback    逻辑过期后的数据库重建查询逻辑
     * @param cacheDataTime 逻辑过期时间
     * @param timeUnit      逻辑过期时间单位
     * @param <R>           返回值泛型
     * @param <ID>          主键 ID 泛型
     * @return 查询到的业务对象（未命中缓存返回 null；已过期则先返回旧数据并异步重建）
     */
    public <R, ID> R queryWithLogicExpire(String prefixKey, String prefixLockKey, ID id, Class<R> type, Function<ID, R> dbFallback, long cacheDataTime, TimeUnit timeUnit) {
        // 1. 从redis中获取缓存
        String key = prefixKey + id;
        String json = stringRedisTemplate.opsForValue().get(key);

        // 2. 判断是否存在
        if (StrUtil.isBlank(json)) {
            // 3. 不存在，缓存未命中，直接返回空
            return null;
        }

        // 4. 缓存命中，将json反序列化为对象
        RedisData redisData = JSONUtil.toBean(json, RedisData.class);
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();
        // 5. 判断是否过期
        if (expireTime.isAfter(LocalDateTime.now())) {
            // 5.1 未过期，返回店铺信息
            return r;
        }

        // 5.2 已过期，需要缓存重建
        // 6. 缓存重建
        // 6.1 尝试获取互斥锁
        String lockKey = prefixLockKey + id;
        boolean lockFlag = tryLock(lockKey);
        // 6.2 判断是否获取互斥锁
        if (lockFlag) {
            // 6.3 获取成功，二次检查，开启独立线程，缓存重建(主线程不阻塞)
            CACHE_REBUILD_EXECUTOR.submit(() -> {
                try {
                    // 6.3.1 重新查 Redis，判断逻辑过期时间是否已被其他线程更新
                    // 获取缓存数据
                    String latestJson = stringRedisTemplate.opsForValue().get(key);
                    // 判断缓存数据是否存在
                    if (StrUtil.isNotBlank(latestJson)) {
                        RedisData latestData = JSONUtil.toBean(latestJson, RedisData.class);
                        if (latestData.getExpireTime().isAfter(LocalDateTime.now())) {
                            // 说明缓存已经被刚释放锁的线程重建过了，直接结束，不再查库
                            return;
                        }
                    }

                    // 依然过期，重建缓存
                    R newR = dbFallback.apply(id);
                    setWithLogicExpire(key, newR, cacheDataTime, timeUnit);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    // 释放锁
                    unlock(lockKey);
                }
            });
        }
        // 6.4 返回过期的商品信息
        return r;
    }

    /**
     * 根据指定 Key 查询缓存并反序列化为指定类型（使用互斥锁解决缓存击穿，结合空值缓存防止缓存穿透）
     *
     * @param prefixKey     缓存 Key 前缀
     * @param prefixLockKey 互斥锁 Key 前缀
     * @param id            业务主键 ID
     * @param type          返回值类型 Class 对象
     * @param dbFallback    缓存未命中时的数据库查询逻辑
     * @param cacheDataTime 正常数据的缓存过期时间
     * @param cacheNullTime 空值的缓存过期时间
     * @param timeUnit      过期时间单位
     * @param <R>           返回值泛型
     * @param <ID>          主键 ID 泛型
     * @return 查询到的业务对象，若数据库不存在则返回 null
     */
    public <R, ID> R queryWithMutex(String prefixKey, String prefixLockKey, ID id, Class<R> type, Function<ID, R> dbFallback, long cacheDataTime, long cacheNullTime, TimeUnit timeUnit) {
        // 1. 从redis中获取缓存
        String key = prefixKey + id;
        String json = stringRedisTemplate.opsForValue().get(key);

        // 2. 存在，直接返回
        if (StrUtil.isNotBlank(json)) {
            return JSONUtil.toBean(json, type);
        }

        // 3. 判断命中的是否为空值， 即“”
        if (json != null) {
            return null;
        }

        // 4. 实现缓存重建
        // 4.1 尝试获取互斥锁
        String lockKey = prefixLockKey + id;
        R r = null;
        boolean isLock = tryLock(lockKey);
        try {
            // 4.2 判断互斥锁是否成功
            if (!isLock) {
                // 4.3 获取失败，则休眠重试
                Thread.sleep(50);
                return queryWithMutex(prefixKey, prefixLockKey, id, type, dbFallback, cacheDataTime, cacheNullTime, timeUnit);
            }

            // 4.4 获取锁成功，做二次检查（Double-check）
            // 获取锁成功后进行二次检查（Double-Check）
            // 防止并发临界点问题：线程A写完缓存并释放锁的瞬间，线程B刚好在锁外判断完缓存未命中并成功抢到锁
            // 此时再次查询Redis，若缓存已重建则直接返回（finally会自动释放锁），避免重复查询数据库
            // 4.4.1 查询redis
            json = stringRedisTemplate.opsForValue().get(key);

            // 4.4.2 存在，直接返回
            if (StrUtil.isNotBlank(json)) {
                return JSONUtil.toBean(json, type);
            }
            // 4.4.3 判断命中的是否为空值， 即“”
            if (json != null) {
                return null;
            }
            // 4.4.4 查询数据库
            // 模拟重建的延时
            Thread.sleep(200);
            r = dbFallback.apply(id);

            if (r == null) {
                // 5. 数据库不存在，redis中写入空值，预防缓存穿透
                this.set(key, "", cacheNullTime, timeUnit);
                return null;
            }

            // 6. 数据库存在，写入redis
            this.set(key, r, cacheDataTime, timeUnit);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            // 7. 当前线程拿到了锁，释放互斥锁
            if (isLock) {
                unlock(lockKey);
            }
        }

        // 8. 返回
        return r;
    }

    /**
     * 尝试获取基于 Redis SETNX 的互斥锁
     *
     * @param key 锁的 Key
     * @return 获取成功返回 true，失败返回 false
     */
    private boolean tryLock(String key) {
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10L, TimeUnit.MINUTES);
        return BooleanUtil.isTrue(flag);
    }

    /**
     * 释放互斥锁
     *
     * @param key 锁的 Key
     */
    private void unlock(String key) {
        stringRedisTemplate.delete(key);
    }
}
