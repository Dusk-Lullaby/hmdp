package com.hmdp;

import com.hmdp.entity.Shop;
import com.hmdp.service.impl.ShopServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import javax.annotation.Resource;
import java.util.concurrent.TimeUnit;

@SpringBootTest
class HmDianPingApplicationTests {

    @Resource
    ShopServiceImpl shopService;

    @Resource
    CacheClient cacheClient;

    @Test
    public void testSaveShop() throws InterruptedException {
        Shop shop = shopService.getById(1);
        cacheClient.setWithLogicExpire(RedisConstants.CACHE_SHOP_KEY + 1, shop, 5, TimeUnit.SECONDS);
    }
}
