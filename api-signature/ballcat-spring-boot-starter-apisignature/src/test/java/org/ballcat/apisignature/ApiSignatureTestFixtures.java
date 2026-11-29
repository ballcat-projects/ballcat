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

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.ballcat.autoconfigure.apisignature.ApiSignatureAutoConfiguration;
import org.ballcat.autoconfigure.apisignature.ApiSignatureProperties;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * 验签测试共用的请求和凭据样例。
 */
final class ApiSignatureTestFixtures {

	static final Object SUBJECT = new Object();

	private static final String MD5 = "6549111068fb4272716508dbf215a8e2";

	private ApiSignatureTestFixtures() {
	}

	static MockHttpServletRequest hmacRequest() {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/orders");
		request.setQueryString("source=partner");
		request.setContent("{\"orderId\":\"TEST-001\",\"amount\":100}".getBytes(StandardCharsets.UTF_8));
		request.addHeader("X-Timestamp", "1793923200000");
		request.addHeader("X-Nonce", "00112233445566778899aabbccddeeff");
		request.addHeader("X-Access-Key", "partner_a_test");
		request.addHeader("X-Signature", "c2bb1d37ff73d6a2bfb043ca3620dfb29b8756c6b586556d99d7ad94f97df8a6");
		return request;
	}

	/**
	 * 放宽时间偏差，供固定签名样例使用。
	 */
	static ApiSignatureProperties properties() {
		ApiSignatureProperties properties = new ApiSignatureProperties();
		properties.setTimestampDiffThreshold(Long.MAX_VALUE);
		return properties;
	}

	static ApiCredentialProvider credentialProvider() {
		return key -> new ApiCredential("legacy-secret", SUBJECT);
	}

	static ApiCredentialProvider legacyProvider(ApiKeyManager manager) {
		return new ApiSignatureAutoConfiguration().apiCredentialProvider(manager);
	}

	static ApiKeyManager manager() {
		return new ApiKeyManager() {
			@Override
			public Object getSubject(String accessKey) {
				return SUBJECT;
			}

			@Override
			public String getSecretKey(Object subject) {
				return "legacy-secret";
			}
		};
	}

	static MockHttpServletRequest legacyRequest() {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/legacy/orders");
		request.setQueryString("a=1&b=2");
		request.setContent("{\"id\":1}".getBytes(StandardCharsets.UTF_8));
		request.addHeader("X-Timestamp", "1790000000000");
		request.addHeader("X-Nonce", "0123456789abcdefghijklmnopqrstuv");
		request.addHeader("X-Access-Key", "legacy-key");
		request.addHeader("X-Signature", MD5.toUpperCase(Locale.ROOT));
		return request;
	}

}
