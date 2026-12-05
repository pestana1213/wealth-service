package com.finance.wealth_service.config;

import com.finance.wealth_service.common.DeviceId;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Gives a controller parameter of type {@link DeviceId} the device named in the
 * request's {@value DeviceId#HEADER} header, or null when there is none or it is
 * not a UUID. Unlike {@code @RequestHeader UUID}, a bad value never answers 400.
 */
@Configuration
class DeviceIdResolver implements WebMvcConfigurer, HandlerMethodArgumentResolver {

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == DeviceId.class;
    }

    @Override
    public DeviceId resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                    NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        return DeviceId.fromHeader(webRequest.getHeader(DeviceId.HEADER));
    }
}
