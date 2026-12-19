package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;
import java.util.Set;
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
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 查询店铺类型列表
     * @return
     */
    @Override
    public Result queryTypeList() {
        String key = "cache:shopType";
        // 1. 从redis中获取店铺类型列表
        String shopTypeJSON = stringRedisTemplate.opsForValue().get(key);

        // 2. 存在，直接返回
        if (StrUtil.isNotBlank(shopTypeJSON)) {
            List<ShopType> shopTypeList = JSONUtil.toList(shopTypeJSON, ShopType.class);
            return Result.ok(shopTypeList);
        }

        // 3. 不存在，查询数据库中的店铺类型
        List<ShopType> shopTypeList =
                baseMapper.selectList(new LambdaQueryWrapper<ShopType>()
                        .orderByAsc(ShopType::getSort, ShopType::getId));

        // 4. 数据库中不存在，报错
        if (shopTypeList == null && shopTypeList.isEmpty()) {
            return Result.fail("店铺类型不存在");
        }

        // 5. 存入redis并返回
        stringRedisTemplate.opsForValue().
                set(key, JSONUtil.toJsonStr(shopTypeList), 30, TimeUnit.MINUTES);
        return Result.ok(shopTypeList);
    }
}
