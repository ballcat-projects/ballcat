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

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

class ApiSignatureFailureHandlerTest {

	@ParameterizedTest
	@CsvSource({ "INVALID_TIMESTAMP, invalid timestamp.", "INVALID_NONCE, invalid nonce.",
			"INVALID_ACCESS_KEY, invalid access key.", "INVALID_SIGNATURE, invalid signature.",
			"INVALID_SECRET_KEY, invalid secret key.", "BODY_READ_FAILED, generate signature error.",
			"SIGNATURE_GENERATION_FAILED, generate signature error.", "REPLAYED_NONCE, invalid nonce." })
	void defaultHandlerPreservesStatusBodyAndEncoding(ApiSignatureFailureReason reason, String message)
			throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		new DefaultApiSignatureFailureHandler().onFailure(new MockHttpServletRequest(), response, reason);
		assertEquals(401, response.getStatus());
		assertEquals("UTF-8", response.getCharacterEncoding());
		assertEquals("application/json;charset=UTF-8", response.getContentType());
		JsonNode body = new ObjectMapper().readTree(response.getContentAsString());
		assertEquals(401, body.get("code").asInt());
		assertEquals(message, body.get("message").asText());
	}

	@ParameterizedTest
	@EnumSource(ApiSignatureFailureReason.class)
	void filterDelegatesRejectionsWithoutWritingADefaultResponse(ApiSignatureFailureReason expected) throws Exception {
		MockHttpServletRequest original = ApiSignatureTestFixtures.legacyRequest();
		HttpServletRequest request = original;
		NonceStore store = (nonce, timeout, unit) -> expected != ApiSignatureFailureReason.REPLAYED_NONCE;
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), store);
		switch (expected) {
			case INVALID_TIMESTAMP:
				original.removeHeader("X-Timestamp");
				break;
			case INVALID_NONCE:
				original.removeHeader("X-Nonce");
				break;
			case INVALID_ACCESS_KEY:
				original.removeHeader("X-Access-Key");
				break;
			case INVALID_SIGNATURE:
				original.removeHeader("X-Signature");
				original.addHeader("X-Signature", "invalid");
				break;
			case INVALID_SECRET_KEY:
				filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
						key -> new ApiCredential("", null), store);
				break;
			case BODY_READ_FAILED:
				request = new HttpServletRequestWrapper(original) {
					@Override
					public ServletInputStream getInputStream() throws IOException {
						throw new IOException("body unavailable");
					}
				};
				break;
			case SIGNATURE_GENERATION_FAILED:
				request = requestWithInvalidEncoding();
				break;
			case REPLAYED_NONCE:
				break;
			default:
				throw new IllegalArgumentException("Unexpected reason: " + expected);
		}
		AtomicInteger calls = new AtomicInteger();
		filter.setFailureHandler((req, response, reason) -> {
			assertEquals(expected, reason);
			assertEquals(200, response.getStatus());
			assertNull(response.getContentType());
			calls.incrementAndGet();
			response.setStatus(422);
			response.setContentType("text/plain;charset=UTF-8");
			response.setHeader("X-Failure", reason.name());
			response.getWriter().write("custom:" + reason.name());
		});
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, (req, res) -> fail("Rejected request entered business"));
		assertEquals(1, calls.get());
		assertEquals(422, response.getStatus());
		assertEquals(expected.name(), response.getHeader("X-Failure"));
		assertEquals("custom:" + expected.name(), response.getContentAsString());
	}

	@Test
	void handlerFailurePropagatesWithoutRetryOrBusinessExecution() {
		IOException failure = new IOException("response unavailable");
		AtomicInteger calls = new AtomicInteger();
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> {
					throw new AssertionError("Failed signature generation must not store a nonce");
				});
		filter.setFailureHandler((request, response, reason) -> {
			assertEquals(ApiSignatureFailureReason.SIGNATURE_GENERATION_FAILED, reason);
			calls.incrementAndGet();
			throw failure;
		});
		assertSame(failure, assertThrows(IOException.class, () -> filter.doFilter(requestWithInvalidEncoding(),
				new MockHttpServletResponse(), (request, response) -> fail("Handler failure entered business"))));
		assertEquals(1, calls.get());
	}

	@ParameterizedTest
	@ValueSource(strings = { "credential", "legacy-credential", "nonce", "business" })
	void backendAndBusinessFailuresDoNotInvokeHandler(String stage) {
		IllegalStateException failure = new IllegalStateException("backend unavailable");
		ApiCredentialProvider provider = key -> {
			if ("credential".equals(stage)) {
				throw failure;
			}
			return new ApiCredential("legacy-secret", new Object());
		};
		if ("legacy-credential".equals(stage)) {
			provider = ApiSignatureTestFixtures.legacyProvider(new ApiKeyManager() {
				@Override
				public Object getSubject(String key) {
					return new Object();
				}

				@Override
				public String getSecretKey(Object subject) {
					throw failure;
				}
			});
		}
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(), provider,
				(nonce, timeout, unit) -> {
					if ("nonce".equals(stage)) {
						throw failure;
					}
					return true;
				});
		filter.setFailureHandler((request, response, reason) -> fail("Backend failure was converted to rejection"));
		assertSame(failure, assertThrows(IllegalStateException.class, () -> filter
			.doFilter(ApiSignatureTestFixtures.legacyRequest(), new MockHttpServletResponse(), (request, response) -> {
				assertEquals("business", stage);
				throw failure;
			})));
		assertNull(SubjectHolder.getSubject());
	}

	@Test
	void rejectsNullHandler() {
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> true);
		assertThrows(IllegalArgumentException.class, () -> filter.setFailureHandler(null));
	}

	private static HttpServletRequest requestWithInvalidEncoding() {
		MockHttpServletRequest request = ApiSignatureTestFixtures.legacyRequest();
		request.setCharacterEncoding("unavailable-charset");
		return request;
	}

}
