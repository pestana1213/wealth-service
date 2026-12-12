package com.finance.wealth_service.config;

import com.finance.wealth_service.common.DeviceId;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.media.UUIDSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;

@Configuration
public class OpenApiConfig {

    static {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(DeviceId.class);
    }

    @Bean
    OpenAPI wealthServiceOpenAPI() {
        return new OpenAPI().info(new Info()
                .title("Wealth Service API")
                .version("v1")
                .description("API to track accounts, buckets, goals and financial transactions.")
                .contact(new Contact().name("Wealth Service")));
    }

    /** Springdoc ignores {@link DeviceId} parameters, so this documents the header they read. */
    @Bean
    OperationCustomizer deviceIdHeader() {
        return (operation, handlerMethod) -> {
            if (Arrays.stream(handlerMethod.getMethodParameters())
                    .anyMatch(parameter -> parameter.getParameterType() == DeviceId.class)) {
                operation.addParametersItem(new HeaderParameter()
                        .name(DeviceId.HEADER)
                        .required(false)
                        .description("The device sending the request, stored on the movement it records "
                                + "and ignored when it is not a UUID.")
                        .schema(new UUIDSchema()));
            }
            return operation;
        };
    }
}
