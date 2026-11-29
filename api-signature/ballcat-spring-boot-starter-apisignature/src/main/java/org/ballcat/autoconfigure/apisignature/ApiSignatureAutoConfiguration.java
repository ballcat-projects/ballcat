/*
 * Copyright 2023-2024 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.ballcat.autoconfigure.apisignature;

import java.util.Collections;

import org.ballcat.apisignature.ApiCredential;
import org.ballcat.apisignature.ApiCredentialProvider;
import org.ballcat.apisignature.ApiKeyManager;
import org.ballcat.apisignature.ApiSignatureFailureHandler;
import org.ballcat.apisignature.ApiSignatureFilter;
import org.ballcat.apisignature.DefaultApiSignatureFailureHandler;
import org.ballcat.apisignature.NonceStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * API 请求签名自动配置类。
 *
 * @author hccake
 * @since 2.0.0
 */
@EnableConfigurationProperties(ApiSignatureProperties.class)
@Configuration(proxyBeanMethods = false)
public class ApiSignatureAutoConfiguration {

	@Bean
	@ConditionalOnMissingBean(ApiSignatureFailureHandler.class)
	public ApiSignatureFailureHandler apiSignatureFailureHandler() {
		return new DefaultApiSignatureFailureHandler();
	}

	/**
	 * 应用未声明 ApiCredentialProvider Bean 时，将 ApiKeyManager 适配为凭据提供者。
	 * @param apiKeyManager 应用提供的凭据查询实现
	 * @return 兼容 ApiKeyManager 的凭据提供者
	 */
	@Bean
	@ConditionalOnMissingBean(ApiCredentialProvider.class)
	public ApiCredentialProvider apiCredentialProvider(ApiKeyManager apiKeyManager) {
		return new LegacyApiCredentialProvider(apiKeyManager);
	}

	@Bean
	public FilterRegistrationBean<ApiSignatureFilter> apiSignatureFilterFilterRegistrationBean(
			ApiSignatureProperties apiSignatureProperties, ApiCredentialProvider credentialProvider,
			NonceStore nonceStore, ApiSignatureFailureHandler failureHandler) {
		ApiSignatureFilter filter = new ApiSignatureFilter(apiSignatureProperties, credentialProvider, nonceStore);
		filter.setFailureHandler(failureHandler);
		FilterRegistrationBean<ApiSignatureFilter> registrationBean = new FilterRegistrationBean<>(filter);
		registrationBean.setUrlPatterns(Collections.singleton("/*"));
		return registrationBean;
	}

	/**
	 * ApiKeyManager 的凭据查询适配器。
	 *
	 * @author Hccake
	 * @since 2.0.0
	 */
	private static final class LegacyApiCredentialProvider implements ApiCredentialProvider {

		private final ApiKeyManager apiKeyManager;

		private LegacyApiCredentialProvider(ApiKeyManager apiKeyManager) {
			this.apiKeyManager = apiKeyManager;
		}

		@Override
		public ApiCredential getCredential(String accessKey) {
			Object subject = this.apiKeyManager.getSubject(accessKey);
			return subject == null ? null : new ApiCredential(this.apiKeyManager.getSecretKey(subject), subject);
		}

	}

}
