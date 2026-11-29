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

package org.ballcat.apisignature;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.ballcat.autoconfigure.apisignature.ApiSignatureAutoConfiguration;
import org.ballcat.autoconfigure.apisignature.ApiSignatureProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ApiSignatureAutoConfigurationTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(ApiSignatureAutoConfiguration.class))
		.withPropertyValues("ballcat.api-signature.timestamp-diff-threshold=9223372036854775807")
		.withBean(NonceStore.class, () -> (nonce, timeout, unit) -> true);

	@Test
	void providerAloneStartsAndAuthenticatesWithoutManager() {
		this.runner.withBean(ApiCredentialProvider.class, () -> key -> new ApiCredential("legacy-secret", null))
			.run(context -> {
				assertNull(context.getStartupFailure());
				assertEquals(0, context.getBeansOfType(ApiKeyManager.class).size());
				assertEquals(1, context.getBeansOfType(FilterRegistrationBean.class).size());
				assertEquals(1, context.getBeansOfType(ApiSignatureFailureHandler.class).size());
				assertEquals(DefaultApiSignatureFailureHandler.class,
						context.getBean(ApiSignatureFailureHandler.class).getClass());
				FilterRegistrationBean<?> registration = context.getBean("apiSignatureFilterFilterRegistrationBean",
						FilterRegistrationBean.class);
				MockHttpServletResponse response = new MockHttpServletResponse();
				registration.getFilter()
					.doFilter(ApiSignatureTestFixtures.legacyRequest(), response,
							(request, result) -> result.getWriter().write("accepted"));
				assertEquals(200, response.getStatus());
				assertEquals("accepted", response.getContentAsString());
			});
	}

	@Test
	void customFailureHandlerReplacesDefault() {
		AtomicInteger calls = new AtomicInteger();
		ApiSignatureFailureHandler handler = (request, response, reason) -> {
			assertEquals(ApiSignatureFailureReason.INVALID_TIMESTAMP, reason);
			calls.incrementAndGet();
			response.setStatus(403);
			response.getWriter().write("custom rejection");
		};
		ApplicationContextRunner contextRunner = this.runner.withBean(ApiSignatureFailureHandler.class, () -> handler)
			.withBean(ApiCredentialProvider.class, () -> key -> new ApiCredential("legacy-secret", null));
		contextRunner.run(context -> {
			assertNull(context.getStartupFailure());
			assertEquals(1, context.getBeansOfType(ApiSignatureFailureHandler.class).size());
			assertSame(handler, context.getBean(ApiSignatureFailureHandler.class));
			MockHttpServletResponse response = new MockHttpServletResponse();
			registration(context).getFilter()
				.doFilter(new MockHttpServletRequest("POST", "/orders"), response,
						(request, result) -> fail("Rejected request entered business"));
			assertEquals(1, calls.get());
			assertEquals(403, response.getStatus());
			assertEquals("custom rejection", response.getContentAsString());
		});
	}

	@Test
	void explicitlyNullProtocolPreventsStartup() {
		this.runner.withBean(ApiKeyManager.class, ApiSignatureTestFixtures::manager)
			.withBean("explicitProperties", ApiSignatureProperties.class, () -> {
				ApiSignatureProperties properties = ApiSignatureTestFixtures.properties();
				properties.setProtocol(null);
				return properties;
			}, definition -> definition.setPrimary(true))
			.run(context -> assertNotNull(context.getStartupFailure()));
	}

	@Test
	void managerAloneUsesDefaultAdapterWithoutDuplicateQueries() {
		AtomicInteger subjects = new AtomicInteger();
		AtomicInteger secrets = new AtomicInteger();
		Object subject = new Object();
		ApiKeyManager manager = new ApiKeyManager() {
			@Override
			public Object getSubject(String key) {
				subjects.incrementAndGet();
				return subject;
			}

			@Override
			public String getSecretKey(Object value) {
				assertSame(subject, value);
				secrets.incrementAndGet();
				return "legacy-secret";
			}
		};
		this.runner.withBean(ApiKeyManager.class, () -> manager).run(context -> {
			assertNull(context.getStartupFailure());
			assertEquals(0, subjects.get());
			assertEquals(0, secrets.get());
			assertEquals(1, context.getBeansOfType(ApiCredentialProvider.class).size());
			assertEquals(SignatureProtocol.MD5, context.getBean(ApiSignatureProperties.class).getProtocol());
			assertSame(context.getBean(ApiSignatureProperties.class), context
				.getBean("ballcat.api-signature-org.ballcat.autoconfigure.apisignature.ApiSignatureProperties"));
			FilterRegistrationBean<?> registration = registration(context);
			assertEquals(Collections.singleton("/*"), registration.getUrlPatterns());
			assertEquals(Ordered.LOWEST_PRECEDENCE, registration.getOrder());
			MockHttpServletResponse response = new MockHttpServletResponse();
			registration.getFilter().doFilter(ApiSignatureTestFixtures.legacyRequest(), response, (request, result) -> {
				assertSame(subject, SubjectHolder.getSubject());
				result.getWriter().write("accepted");
			});
			assertEquals("accepted", response.getContentAsString());
			assertEquals(1, subjects.get());
			assertEquals(1, secrets.get());
			MockHttpServletResponse unsignedResponse = new MockHttpServletResponse();
			registration.getFilter()
				.doFilter(new MockHttpServletRequest("GET", "/"), unsignedResponse,
						(request, result) -> fail("Default configuration must protect requests"));
			assertEquals(401, unsignedResponse.getStatus());
		});
	}

	@Test
	void userProviderWinsAndDoesNotFallBackOnMissingCredentialOrFailure() {
		IllegalStateException failure = new IllegalStateException("provider failed");
		AtomicReference<ApiCredentialProvider> source = new AtomicReference<>(
				key -> new ApiCredential("legacy-secret", null));
		AtomicInteger queries = new AtomicInteger();
		ApiCredentialProvider provider = key -> {
			queries.incrementAndGet();
			return source.get().getCredential(key);
		};
		this.runner.withBean(ApiKeyManager.class, ApiSignatureAutoConfigurationTest::unusedManager)
			.withBean(ApiCredentialProvider.class, () -> provider)
			.run(context -> {
				assertNull(context.getStartupFailure());
				assertEquals(1, context.getBeansOfType(ApiCredentialProvider.class).size());
				ApiSignatureFilter filter = (ApiSignatureFilter) registration(context).getFilter();
				MockHttpServletResponse response = new MockHttpServletResponse();
				filter.doFilter(ApiSignatureTestFixtures.legacyRequest(), response,
						(request, result) -> result.getWriter().write("accepted"));
				assertEquals("accepted", response.getContentAsString());
				assertEquals(1, queries.get());
				source.set(key -> null);
				MockHttpServletResponse rejected = new MockHttpServletResponse();
				filter.doFilter(ApiSignatureTestFixtures.legacyRequest(), rejected,
						(request, result) -> fail("Missing credential entered business"));
				assertEquals(401, rejected.getStatus());
				assertTrue(rejected.getContentAsString().contains("invalid access key."));
				source.set(key -> {
					throw failure;
				});
				assertSame(failure,
						assertThrows(IllegalStateException.class,
								() -> filter.doFilter(ApiSignatureTestFixtures.legacyRequest(),
										new MockHttpServletResponse(),
										(request, result) -> fail("Provider failure entered business"))));
				assertEquals(3, queries.get());
			});
	}

	@Test
	void missingCredentialDependenciesPreventStartup() {
		this.runner.run(context -> assertNotNull(context.getStartupFailure()));
	}

	@Test
	void missingNonceStorePreventsStartup() {
		new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(ApiSignatureAutoConfiguration.class))
			.withBean(ApiKeyManager.class, ApiSignatureTestFixtures::manager)
			.run(context -> assertNotNull(context.getStartupFailure()));
	}

	@Test
	void ambiguousProvidersPreventStartupEvenWithManagerPresent() {
		this.runner.withBean(ApiKeyManager.class, ApiSignatureTestFixtures::manager)
			.withBean("firstProvider", ApiCredentialProvider.class, () -> key -> new ApiCredential("first", null))
			.withBean("secondProvider", ApiCredentialProvider.class, () -> key -> new ApiCredential("second", null))
			.run(context -> assertNotNull(context.getStartupFailure()));
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void managersNeedAUniqueCandidateOnlyForDefaultAdapter(boolean provider) {
		ApplicationContextRunner candidates = this.runner
			.withBean("firstManager", ApiKeyManager.class, ApiSignatureTestFixtures::manager)
			.withBean("secondManager", ApiKeyManager.class, ApiSignatureTestFixtures::manager);
		if (provider) {
			candidates = candidates.withBean(ApiCredentialProvider.class,
					() -> key -> new ApiCredential("legacy-secret", null));
		}
		candidates.run(context -> {
			if (provider) {
				assertAuthenticates(context);
			}
			else {
				assertNotNull(context.getStartupFailure());
			}
		});
	}

	@Test
	void invalidProtocolConfigurationPreventsStartup() {
		this.runner.withBean(ApiKeyManager.class, ApiSignatureTestFixtures::manager)
			.withPropertyValues("ballcat.api-signature.protocol=ROT13")
			.run(context -> assertNotNull(context.getStartupFailure()));
	}

	@Test
	void blankProtocolUsesMd5AndStillProtectsRequests() {
		this.runner.withBean(ApiKeyManager.class, ApiSignatureTestFixtures::manager)
			.withPropertyValues("ballcat.api-signature.protocol=")
			.run(context -> {
				assertAuthenticates(context);
				assertEquals(SignatureProtocol.MD5, context.getBean(ApiSignatureProperties.class).getProtocol());
				MockHttpServletResponse response = new MockHttpServletResponse();
				registration(context).getFilter()
					.doFilter(new MockHttpServletRequest("GET", "/"), response,
							(request, result) -> fail("Blank protocol configuration must not bypass verification"));
				assertEquals(401, response.getStatus());
			});
	}

	@Test
	void explicitHmacConfigurationAuthenticatesPublishedVector() {
		this.runner
			.withBean(ApiCredentialProvider.class,
					() -> key -> new ApiCredential("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=", null))
			.withPropertyValues("ballcat.api-signature.protocol=HMAC_SHA256")
			.run(context -> {
				assertNull(context.getStartupFailure());
				MockHttpServletResponse response = new MockHttpServletResponse();
				registration(context).getFilter()
					.doFilter(ApiSignatureTestFixtures.hmacRequest(), response,
							(request, result) -> result.getWriter().write("accepted"));
				assertEquals("accepted", response.getContentAsString());
			});
	}

	@ParameterizedTest
	@MethodSource("configurations")
	void configurationOverridesRemainTheOnlyRegistration(Class<?> configuration) {
		ApplicationContextRunner contextRunner = new ApplicationContextRunner().withInitializer(context -> {
			DefaultListableBeanFactory factory = (DefaultListableBeanFactory) context.getBeanFactory();
			factory.setAllowCircularReferences(false);
			factory.setAllowBeanDefinitionOverriding(false);
		})
			.withUserConfiguration(configuration)
			.withPropertyValues("ballcat.api-signature.timestamp-diff-threshold=9223372036854775807")
			.withBean(NonceStore.class, () -> (nonce, timeout, unit) -> true)
			.withBean(ApiCredentialProvider.class, () -> key -> new ApiCredential("legacy-secret", null));
		contextRunner.run(context -> {
			assertAuthenticates(context);
			assertEquals(37, registration(context).getOrder());
		});
	}

	static Stream<Class<?>> configurations() {
		return Stream.of(PlainOverride.class, BeanOverride.class, ProxiedOverride.class);
	}

	private static FilterRegistrationBean<?> registration(AssertableApplicationContext context) {
		assertEquals(1, context.getBeansOfType(FilterRegistrationBean.class).size());
		return context.getBean("apiSignatureFilterFilterRegistrationBean", FilterRegistrationBean.class);
	}

	private static void assertAuthenticates(AssertableApplicationContext context) throws Exception {
		assertNull(context.getStartupFailure());
		MockHttpServletResponse response = new MockHttpServletResponse();
		registration(context).getFilter()
			.doFilter(ApiSignatureTestFixtures.legacyRequest(), response,
					(request, result) -> result.getWriter().write("accepted"));
		assertEquals(200, response.getStatus());
		assertEquals("accepted", response.getContentAsString());
	}

	private static ApiKeyManager unusedManager() {
		return new ApiKeyManager() {
			@Override
			public Object getSubject(String key) {
				fail("Unused manager was queried");
				return null;
			}

			@Override
			public String getSecretKey(Object subject) {
				fail("Unused manager was queried");
				return null;
			}
		};
	}

	@Configuration(proxyBeanMethods = false)
	static class PlainOverride extends ApiSignatureAutoConfiguration {

		@Override
		public FilterRegistrationBean<ApiSignatureFilter> apiSignatureFilterFilterRegistrationBean(
				ApiSignatureProperties properties, ApiCredentialProvider provider, NonceStore store,
				ApiSignatureFailureHandler failureHandler) {
			FilterRegistrationBean<ApiSignatureFilter> bean = super.apiSignatureFilterFilterRegistrationBean(properties,
					provider, store, failureHandler);
			bean.setOrder(37);
			return bean;
		}

	}

	@Configuration(proxyBeanMethods = false)
	static class BeanOverride extends ApiSignatureAutoConfiguration {

		@Bean
		@Override
		public FilterRegistrationBean<ApiSignatureFilter> apiSignatureFilterFilterRegistrationBean(
				ApiSignatureProperties properties, ApiCredentialProvider provider, NonceStore store,
				ApiSignatureFailureHandler failureHandler) {
			FilterRegistrationBean<ApiSignatureFilter> bean = super.apiSignatureFilterFilterRegistrationBean(properties,
					provider, store, failureHandler);
			bean.setOrder(37);
			return bean;
		}

	}

	@Configuration
	static class ProxiedOverride extends ApiSignatureAutoConfiguration {

		@Bean
		@Override
		public FilterRegistrationBean<ApiSignatureFilter> apiSignatureFilterFilterRegistrationBean(
				ApiSignatureProperties properties, ApiCredentialProvider provider, NonceStore store,
				ApiSignatureFailureHandler failureHandler) {
			FilterRegistrationBean<ApiSignatureFilter> bean = super.apiSignatureFilterFilterRegistrationBean(properties,
					provider, store, failureHandler);
			bean.setOrder(37);
			return bean;
		}

	}

}
