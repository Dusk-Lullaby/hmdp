package com.hmdp.utils;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.UserDTO;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 刷新拦截器
 */
public class RefreshInterceptor implements HandlerInterceptor {

    private final StringRedisTemplate stringRedisTemplate;

    public RefreshInterceptor(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * 前置拦截器 刷新redis过期时间
     * @param request
     * @param response
     * @param handler
     * @return
     * @throws Exception
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {

        // 1. 从请求头中获取token
        String token = request.getHeader("authorization");

        // 2. 如果token不为空，通过token作为key查询redis
        if (token != null && !token.isEmpty()) {
            String key = RedisConstants.LOGIN_USER_KEY + token;
            Map<Object, Object> map = stringRedisTemplate.opsForHash().entries(key);

            // 3. 将查询到的用户信息放入临时变量ThreadLocal，并设置刷新时间
            if (!map.isEmpty()) {
                UserDTO userDTO = new UserDTO();
                BeanUtil.fillBeanWithMap(map, userDTO, false);
                UserHolder.saveUser(userDTO);
                // 刷新时间
                stringRedisTemplate.expire(key, RedisConstants.LOGIN_USER_TTL, TimeUnit.MINUTES);
            }
        }

        // 4. 放行所有请求
        return true;
    }

    /**
     * 后置拦截器 清理ThreadLocal
     * @param request
     * @param response
     * @param handler
     * @param ex
     * @throws Exception
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        UserHolder.removeUser();
    }
}
