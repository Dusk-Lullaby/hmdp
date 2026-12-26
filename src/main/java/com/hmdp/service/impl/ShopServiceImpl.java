package com.hmdp.service.impl;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.cache.CacheProperties;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Resource
    private ShopMapper shopMapper;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CacheClient cacheClient;


    /**
     * 根据id查询商铺信息
     * @param id
     * @return
     */
    @Override
    public Result queryById(Long id) {
        // 缓存穿透
        //Shop shop = queryWithPassThrough(id);

/*
        Shop shop = cacheClient.queryWithPassThrough(
         RedisConstants.CACHE_SHOP_KEY,
         id,
         Shop.class,
         id2 -> baseMapper.selectById(id2),
         RedisConstants.CACHE_SHOP_TTL,
         RedisConstants.CACHE_NULL_TTL,
         TimeUnit.MINUTES);
*/

/*
        Shop shop = cacheClient.queryWithPassThrough (
                RedisConstants.CACHE_SHOP_KEY,
                id,
                Shop.class,
                this::getById,
                RedisConstants.CACHE_SHOP_TTL,
                RedisConstants.CACHE_NULL_TTL,
                TimeUnit.MINUTES
        );
*/

        // 互斥锁解决缓存击穿
        //Shop shop = queryWithMutex(id);

/*
        Shop shop = cacheClient.queryWithMutex(
                RedisConstants.CACHE_SHOP_KEY,
                RedisConstants.LOCK_SHOP_KEY,
                id,
                Shop.class,
                this::getById,
                RedisConstants.CACHE_SHOP_TTL,
                RedisConstants.CACHE_NULL_TTL,
                TimeUnit.MINUTES
        );
*/

        // 逻辑过期解决缓存击穿
        //Shop shop = queryWithLogicExpire(id);

        Shop shop = cacheClient.queryWithLogicExpire(
                RedisConstants.CACHE_SHOP_KEY,
                RedisConstants.LOCK_SHOP_KEY,
                id,
                Shop.class,
                this::getById,
                RedisConstants.CACHE_SHOP_TTL,
                TimeUnit.MINUTES);

        return Result.ok(shop);
    }

/*
    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
*/
    /**
     * 根据商铺ID查询商铺信息（使用逻辑过期解决缓存击穿）
     * @param id
     * @return
     */
/*
    public Shop queryWithLogicExpire(Long id) {
        // 1. 从redis中获取缓存
        String key = RedisConstants.CACHE_SHOP_KEY + id;
        String shopJson = stringRedisTemplate.opsForValue().get(key);

        // 2. 判断是否存在
        if (StrUtil.isBlank(shopJson)) {
            // 3. 不存在，缓存未命中，直接返回空
            return null;
        }

        // 4. 缓存命中，将json反序列化为对象
        RedisData redisData = JSONUtil.toBean(shopJson, RedisData.class);
        Shop shop = JSONUtil.toBean((JSONObject) redisData.getData(), Shop.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        // 5. 判断是否过期
        if (expireTime.isAfter(LocalDateTime.now())) {
            // 5.1 未过期，返回店铺信息
            return shop;
        }

        // 5.2 已过期，需要缓存重建
        // 6. 缓存重建
        // 6.1 尝试获取互斥锁
        String lockKey = RedisConstants.LOCK_SHOP_KEY + id;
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
                    saveShop2Redis(id, 20L);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    // 释放锁
                    unlock(lockKey);
                }
            });
        }
        // 6.4 返回过期的商品信息
        return shop;
    }
*/

    /**
     * 根据商铺ID查询商铺信息（使用互斥锁解决缓存击穿，结合空值缓存防止缓存穿透）
     * @param id
     * @return
     */
/*
    public Shop queryWithMutex(Long id) {
        // 1. 从redis中获取缓存
        String key = RedisConstants.CACHE_SHOP_KEY + id;
        String shopStr = stringRedisTemplate.opsForValue().get(key);

        // 2. 存在，直接返回
        if (StrUtil.isNotBlank(shopStr)) {
            return JSONUtil.toBean(shopStr, Shop.class);
        }

        // 3. 判断命中的是否为空值， 即“”
        if (shopStr != null) {
            return null;
        }

        // 4. 实现缓存重建
        // 4.1 尝试获取互斥锁
        String lockKey = RedisConstants.LOCK_SHOP_KEY + id;
        Shop shop = null;
        boolean isLock = tryLock(lockKey);
        try {
            // 4.2 判断互斥锁是否成功
            if (!isLock) {
                // 4.3 获取失败，则休眠重试
                Thread.sleep(50);
                return queryWithMutex(id);
            }

            // 4.4 获取锁成功，做二次检查（Double-check）
            // 获取锁成功后进行二次检查（Double-Check）
            // 防止并发临界点问题：线程A写完缓存并释放锁的瞬间，线程B刚好在锁外判断完缓存未命中并成功抢到锁
            // 此时再次查询Redis，若缓存已重建则直接返回（finally会自动释放锁），避免重复查询数据库
            // 4.4.1 查询redis
            shopStr = stringRedisTemplate.opsForValue().get(key);

            // 4.4.2 存在，直接返回
            if (StrUtil.isNotBlank(shopStr)) {
                return JSONUtil.toBean(shopStr, Shop.class);
            }
            // 4.4.3 判断命中的是否为空值， 即“”
            if (shopStr != null) {
                return null;
            }
            // 4.4.4 查询数据库
            // 模拟重建的延时
            Thread.sleep(200);
            shop = shopMapper.selectById(id);

            if (shop == null) {
                // 5. 数据库不存在，redis中写入空值，预防缓存穿透
                stringRedisTemplate.opsForValue().set(key, "",
                        RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
                return null;
            }

            // 6. 数据库存在，写入redis
            stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(shop),
                    RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            // 7. 当前线程拿到了锁，释放互斥锁
            if (isLock) {
                unlock(lockKey);
            }
        }

        // 8. 返回
        return shop;
    }
*/

    /**
     * 根据商铺ID查询商铺信息（使用空值缓存防止缓存穿透）
     * @param id
     * @return
     */
/*
    public Shop queryWithPassThrough(Long id) {
        // 1. 从redis中获取缓存
        String key = RedisConstants.CACHE_SHOP_KEY + id;
        String shopJson = stringRedisTemplate.opsForValue().get(key);

        // 2. 存在，直接返回
        if (StrUtil.isNotBlank(shopJson)) {
            return JSONUtil.toBean(shopJson, Shop.class);
        }

        // 判断命中的是否为空值
        if (shopJson != null) {
            return null;
        }

        //3. 不存在，查询数据库
        Shop shop = shopMapper.selectById(id);

        // 4. 不存在，写入空值，预防缓存穿透
        if (shop == null) {
            // 将空值写入redis
            stringRedisTemplate.opsForValue().set(key, "",
                    RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
            return null;
        }

        // 5. 存在，写入redis
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(shop),
                RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);

        return shop;
    }
*/

    /**
     * 尝试获取锁
     * @param key
     * @return
     */
/*
    private boolean tryLock(String key) {
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1",
                RedisConstants.LOCK_SHOP_TTL, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }
*/

    /**
     * 尝试释放锁
     * @param key
     * @return
     */
/*
    private void unlock(String key) {
        Boolean flag = stringRedisTemplate.delete(key);
    }
*/

    /**
     * 将商铺数据封装逻辑过期时间后写入 Redis（用于热点数据缓存预热或异步重建，不设置物理 TTL）
     * @param id
     * @param expireSeconds
     */
/*
    public void saveShop2Redis(Long id, Long expireSeconds) throws InterruptedException {
        // 1. 查询店铺数据
        Shop shop = getById(id);
        Thread.sleep(200);

        // 2. 封装逻辑过期时间
        RedisData redisData = new RedisData();
        redisData.setData(shop);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(expireSeconds));

        // 3. 写入redis
        stringRedisTemplate.opsForValue()
                .set(RedisConstants.CACHE_SHOP_KEY + id, JSONUtil.toJsonStr(redisData));
    }
*/

    /**
     * 更新商铺信息
     * @param shop
     * @return
     */
    @Override
    @Transactional
    public Result updateShop(Shop shop) {
        Long id = shop.getId();
        if (id == null) {
            return Result.fail("id不能为空");
        }

        // 1. 修改数据库信息
        baseMapper.updateById(shop);
        // 2. 删除缓存（懒加载）
        String key = RedisConstants.CACHE_SHOP_KEY + shop.getId();
        stringRedisTemplate.delete(key);
        return Result.ok();
    }
}
