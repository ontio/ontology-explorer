package com.github.ontio.aop;

import com.github.ontio.config.ParamsConfig;
import com.github.ontio.exception.ExplorerException;
import com.github.ontio.util.ErrorInfo;
import com.github.ontio.util.Helper;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.servlet.http.HttpServletRequest;
import java.util.Collections;

/**
 * @author zhouq
 * @version 1.0
 * @date 2019/5/15
 */
@Component
@Aspect
@Slf4j
public class RequestLimitAspect {

    private final ParamsConfig paramsConfig;

    private final StringRedisTemplate redisTemplate;

    @Autowired
    public RequestLimitAspect(ParamsConfig paramsConfig, StringRedisTemplate redisTemplate) {
        this.paramsConfig = paramsConfig;
        this.redisTemplate = redisTemplate;
    }

    @Before("execution(public * com.github.ontio.controller.*.*(..)) && @annotation(limit)")
    public void requestLimit(JoinPoint joinpoint, RequestLimit limit) {
        // 接收到请求，记录请求内容
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attributes.getRequest();

        String ip = Helper.getHttpReqRealIp(request);
        String url = request.getRequestURL().toString();
        String queryStr = request.getQueryString();
        if (Helper.isEmptyOrNull(queryStr)) {
            queryStr = "";
        }
//        String key = "req_limit_".concat(url).concat(queryStr).concat("_").concat(ip);
        String key = "req_limit_".concat(url).concat("_").concat(ip);
//        String key = "req_limit_".concat(ip);

        long count = incrWithExpireMs(redisTemplate, key, paramsConfig.REQLIMIT_EXPIRE_MILLISECOND);
        if (count > limit.count()) {
            log.warn("用户IP[" + ip + "]访问地址[" + url + "?" + queryStr + "]超过了限定的次数[" + limit.count() + "]");
            throw new ExplorerException(ErrorInfo.REQ_TIME_EXCEED.code(), ErrorInfo.REQ_TIME_EXCEED.desc(), false);
        }
    }

    private static final DefaultRedisScript<Long> RATE_LIMIT_SCRIPT = new DefaultRedisScript<>(
            "local current = redis.call('INCR', KEYS[1]) " +
                    "if current == 1 then " +
                    "    redis.call('PEXPIRE', KEYS[1], ARGV[1]) " +
                    "end " +
                    "return current",
            Long.class
    );

    public long incrWithExpireMs(StringRedisTemplate redisTemplate, String key, long expireMs) {
        Long count = redisTemplate.execute(
                RATE_LIMIT_SCRIPT,
                Collections.singletonList(key),
                String.valueOf(expireMs)
        );
        return count != null ? count : 0L;
    }

}
