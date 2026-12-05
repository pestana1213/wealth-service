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

    /** A {@link DeviceId} parameter is read from a header, so it is documented as one. */
    @Bean
    OperationCustomizer deviceIdHeader() {
        return (operation, handlerMethod) -> {
            if (Arrays.stream(handlerMethod.getMethodParameters())
                    .anyMatch(parameter -> parameter.getParameterType() == DeviceId.class)) {
                operation.addParametersItem(new HeaderParameter()
                        .name(DeviceId.HEADER)
                        .required(false)
                        .description("The device sending the request, kept on the movement it records. "
                                + "A value that is not a UUID is ignored.")
                        .schema(new UUIDSchema()));
            }
            return operation;
        };
    }
}
