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
import java.io.PrintWriter;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.servlet.ServletException;
import javax.servlet.ServletInputStream;
import javax.servlet.ServletRequest;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;

import org.ballcat.apisignature.protocol.RequestSignatureProtocol;
import org.ballcat.apisignature.protocol.SignatureInput;
import org.ballcat.autoconfigure.apisignature.ApiSignatureProperties;
import org.ballcat.web.util.RepeatBodyRequestWrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.StreamUtils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ApiSignatureFilterTest {

	@ParameterizedTest
	@CsvSource({ "MD5, GBK", "HMAC_SHA256, UTF-8" })
	void acceptsCurrentRequestAndPreservesBodyForBusiness(SignatureProtocol protocol, String encoding)
			throws Exception {
		String body = "{\"name\":\"张三\"}";
		byte[] bodyBytes = body.getBytes(Charset.forName(encoding));
		String secretKey = protocol == SignatureProtocol.MD5 ? "legacy-secret"
				: "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
		SignatureInput input = SignatureInput.builder()
			.httpMethod("POST")
			.requestURI("/api/orders")
			.queryString("a=1&b=2")
			.requestBody(bodyBytes)
			.characterEncoding(encoding)
			.timestamp(String.valueOf(System.currentTimeMillis()))
			.nonce("00112233445566778899aabbccddeeff")
			.accessKey("test-key")
			.build();
		ApiSignatureProperties config = new ApiSignatureProperties();
		config.setProtocol(protocol);
		ApiSignatureFilter filter = new ApiSignatureFilter(config,
				key -> new ApiCredential(secretKey, ApiSignatureTestFixtures.SUBJECT), (nonce, timeout, unit) -> true);
		MockHttpServletRequest request = new MockHttpServletRequest(input.getHttpMethod(), input.getRequestURI());
		request.setQueryString(input.getQueryString());
		request.setContent(bodyBytes);
		request.setCharacterEncoding(encoding);
		request.addHeader("X-Timestamp", input.getTimestamp());
		request.addHeader("X-Nonce", input.getNonce());
		request.addHeader("X-Access-Key", input.getAccessKey());
		request.addHeader("X-Signature", RequestSignatureProtocol.forProtocol(protocol).sign(input, secretKey));
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (req, res) -> {
			assertSame(ApiSignatureTestFixtures.SUBJECT, SubjectHolder.getSubject());
			assertArrayEquals(bodyBytes, StreamUtils.copyToByteArray(req.getInputStream()));
			assertEquals(body, req.getReader().readLine());
			res.getWriter().write("accepted");
		});

		assertEquals(200, response.getStatus());
		assertEquals("accepted", response.getContentAsString());
		assertNull(SubjectHolder.getSubject());
	}

	@Test
	void invalidSignatureDoesNotConsumeNonceAndValidRetryEntersBusiness() throws Exception {
		Set<String> nonces = new HashSet<>();
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> nonces.add(nonce));
		MockHttpServletRequest invalid = ApiSignatureTestFixtures.legacyRequest();
		invalid.removeHeader("X-Signature");
		invalid.addHeader("X-Signature", "00000000000000000000000000000000");
		assertRejected(filter, invalid, "invalid signature.");
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(ApiSignatureTestFixtures.legacyRequest(), response, (request, result) -> {
			assertSame(ApiSignatureTestFixtures.SUBJECT, SubjectHolder.getSubject());
			result.getWriter().write("accepted");
		});
		assertEquals(200, response.getStatus());
		assertEquals("accepted", response.getContentAsString());
		assertNull(SubjectHolder.getSubject());
		assertRejected(filter, ApiSignatureTestFixtures.legacyRequest(), "invalid nonce.");
	}

	@Test
	void providerCanAuthenticateWithoutSubject() throws Exception {
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				key -> new ApiCredential("legacy-secret", null), (nonce, timeout, unit) -> true);
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(ApiSignatureTestFixtures.legacyRequest(), response, (request, result) -> {
			assertNull(SubjectHolder.getSubject());
			result.getWriter().write("accepted");
		});
		assertEquals("accepted", response.getContentAsString());
		assertEquals(200, response.getStatus());
		assertNull(SubjectHolder.getSubject());
	}

	@ParameterizedTest
	@ValueSource(strings = { "9223372036854775808", "99999999999999999999999999999999999999" })
	void unparseableTimestampIsAnAuthenticationFailure(String timestamp) throws Exception {
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> true);
		MockHttpServletRequest request = ApiSignatureTestFixtures.legacyRequest();
		request.removeHeader("X-Timestamp");
		request.addHeader("X-Timestamp", timestamp);
		assertRejected(filter, request, "invalid timestamp.");
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 1 })
	void failedBodyReadsCannotAuthenticateAsEmptyEvenThroughNestedWrappers(int nesting) throws Exception {
		MockHttpServletRequest original = ApiSignatureTestFixtures.legacyRequest();
		original.removeHeader("X-Signature");
		original.addHeader("X-Signature", "98c49471eae415c994492b41e336915c");
		HttpServletRequest request = new HttpServletRequestWrapper(original) {
			@Override
			public ServletInputStream getInputStream() throws IOException {
				throw new IOException("unavailable request body");
			}
		};
		for (int level = 0; level < nesting; level++) {
			request = new HttpServletRequestWrapper(new RepeatBodyRequestWrapper(request));
		}
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> {
					fail("Failed reads must not store a nonce");
					return false;
				});
		assertRejected(filter, request, "generate signature error.");
	}

	@Test
	void errorResponseSelectsUtf8BeforeObtainingWriter() throws Exception {
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> true);
		MockHttpServletResponse response = new MockHttpServletResponse() {
			@Override
			public PrintWriter getWriter() throws UnsupportedEncodingException {
				assertEquals("UTF-8", getCharacterEncoding());
				assertEquals("application/json;charset=UTF-8", getContentType());
				return super.getWriter();
			}
		};
		filter.doFilter(new MockHttpServletRequest("POST", "/legacy/orders"), response,
				(request, result) -> fail("Missing headers must be rejected"));
		assertEquals(401, response.getStatus());
		assertEquals("UTF-8", response.getCharacterEncoding());
		assertEquals("application/json;charset=UTF-8", response.getContentType());
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "unavailable-charset" })
	void hmacUsesRawBodyRegardlessOfDeclaredEncoding(String characterEncoding) throws Exception {
		MockHttpServletRequest request = ApiSignatureTestFixtures.hmacRequest();
		byte[] body = { 0, (byte) 255, (byte) 128, 13, 10 };
		request.setContent(body);
		request.setCharacterEncoding(characterEncoding);
		request.removeHeader("X-Signature");
		// 固定签名基于原始字节计算，编码声明不参与 HMAC 正文摘要。
		request.addHeader("X-Signature", "5d6939594bd3319ee88fd180fd3ff62dba1d1ad48e3ae12f5b643974fcdd2e49");
		MockHttpServletResponse response = new MockHttpServletResponse();
		hmacFilter().doFilter(request, response, (req, res) -> {
			assertArrayEquals(body, StreamUtils.copyToByteArray(req.getInputStream()));
			res.getWriter().write("accepted");
		});
		assertEquals(200, response.getStatus());
		assertEquals("accepted", response.getContentAsString());
	}

	@ParameterizedTest
	@CsvSource({ "X-Signature, C2BB1D37FF73D6A2BFB043CA3620DFB29B8756C6B586556D99D7AD94F97DF8A6, invalid signature.",
			"X-Signature, abc, invalid signature.", "X-Nonce, 00112233445566778899AABBCCDDEEFF, invalid nonce.",
			"X-Access-Key, key.value, invalid access key.", "X-Timestamp, １７９３９２３２０００００, invalid timestamp." })
	void hmacRejectsFieldsOutsideProtocolFormat(String header, String value, String message) throws Exception {
		MockHttpServletRequest request = ApiSignatureTestFixtures.hmacRequest();
		request.removeHeader(header);
		request.addHeader(header, value);
		assertRejected(hmacFilter(), request, message);
	}

	@ParameterizedTest
	@CsvSource({ "MD5, X-Timestamp, invalid timestamp.", "MD5, X-Nonce, invalid nonce.",
			"MD5, X-Access-Key, invalid access key.", "MD5, X-Signature, invalid signature.",
			"HMAC_SHA256, X-Timestamp, invalid timestamp.", "HMAC_SHA256, X-Nonce, invalid nonce.",
			"HMAC_SHA256, X-Access-Key, invalid access key.", "HMAC_SHA256, X-Signature, invalid signature." })
	void invalidHeaderCountRejectsBeforeCredentialLookupAndBodyRead(SignatureProtocol protocol, String header,
			String message) throws Exception {
		ApiSignatureProperties config = ApiSignatureTestFixtures.properties();
		config.setProtocol(protocol);
		ApiSignatureFilter filter = new ApiSignatureFilter(config, key -> {
			throw new AssertionError("Invalid headers must not query credentials");
		}, (nonce, timeout, unit) -> {
			throw new AssertionError("Invalid headers must not store a nonce");
		});
		for (boolean duplicate : new boolean[] { false, true }) {
			MockHttpServletRequest original = protocol == SignatureProtocol.MD5
					? ApiSignatureTestFixtures.legacyRequest() : ApiSignatureTestFixtures.hmacRequest();
			if (duplicate) {
				original.addHeader(header, original.getHeader(header));
			}
			else {
				original.removeHeader(header);
			}
			HttpServletRequest request = new HttpServletRequestWrapper(original) {
				@Override
				public ServletInputStream getInputStream() {
					throw new AssertionError("Invalid headers must not read the body");
				}
			};
			assertRejected(filter, request, message);
		}
	}

	@Test
	void missingRequiredDependenciesPreventFilterCreation() {
		assertThrows(IllegalArgumentException.class, () -> new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				null, (nonce, timeout, unit) -> true));
		assertThrows(IllegalArgumentException.class, () -> new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), null));
	}

	@Test
	void nullLegacySubjectIsRejectedBeforeSecretLookup() throws Exception {
		ApiKeyManager manager = new ApiKeyManager() {
			@Override
			public Object getSubject(String key) {
				return null;
			}

			@Override
			public String getSecretKey(Object subject) {
				fail("No secret lookup without a legacy subject");
				return null;
			}
		};
		assertRejected(
				new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
						ApiSignatureTestFixtures.legacyProvider(manager), (nonce, timeout, unit) -> true),
				ApiSignatureTestFixtures.legacyRequest(), "invalid access key.");
	}

	@Test
	void missingCredentialAndEmptySecretRejectTheRequest() throws Exception {
		assertRejected(
				new ApiSignatureFilter(ApiSignatureTestFixtures.properties(), key -> null,
						(nonce, timeout, unit) -> true),
				ApiSignatureTestFixtures.legacyRequest(), "invalid access key.");
		assertRejected(
				new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
						key -> new ApiCredential("", ApiSignatureTestFixtures.SUBJECT), (nonce, timeout, unit) -> true),
				ApiSignatureTestFixtures.legacyRequest(), "invalid secret key.");
	}

	@Test
	void businessFailureClearsSubjectAndKeepsNonce() throws Exception {
		Set<String> nonces = new HashSet<>();
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> nonces.add(nonce));
		ServletException failure = new ServletException("business failed");
		assertSame(failure, assertThrows(ServletException.class, () -> filter
			.doFilter(ApiSignatureTestFixtures.legacyRequest(), new MockHttpServletResponse(), (request, response) -> {
				assertSame(ApiSignatureTestFixtures.SUBJECT, SubjectHolder.getSubject());
				throw failure;
			})));
		assertNull(SubjectHolder.getSubject());
		assertRejected(filter, ApiSignatureTestFixtures.legacyRequest(), "invalid nonce.");
	}

	@ParameterizedTest
	@EnumSource(SignatureProtocol.class)
	void concurrentReplaysAllowOnlyOneBusinessExecution(SignatureProtocol protocol) throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(2);
		Set<String> nonces = ConcurrentHashMap.newKeySet();
		NonceStore store = (nonce, timeout, unit) -> {
			try {
				barrier.await(5, TimeUnit.SECONDS);
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
			return nonces.add(nonce);
		};
		ApiSignatureProperties config = ApiSignatureTestFixtures.properties();
		config.setProtocol(protocol);
		String key = protocol == SignatureProtocol.MD5 ? "legacy-secret"
				: "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
		ApiSignatureFilter filter = new ApiSignatureFilter(config,
				accessKey -> new ApiCredential(key, ApiSignatureTestFixtures.SUBJECT), store);
		AtomicInteger entered = new AtomicInteger();
		Callable<Integer> action = () -> {
			MockHttpServletResponse response = new MockHttpServletResponse();
			filter.doFilter(
					protocol == SignatureProtocol.MD5 ? ApiSignatureTestFixtures.legacyRequest()
							: ApiSignatureTestFixtures.hmacRequest(),
					response, (request, result) -> entered.incrementAndGet());
			assertNull(SubjectHolder.getSubject());
			return response.getStatus();
		};
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Integer> first = executor.submit(action);
			Future<Integer> second = executor.submit(action);
			Set<Integer> statuses = new HashSet<>();
			statuses.add(first.get(10, TimeUnit.SECONDS));
			statuses.add(second.get(10, TimeUnit.SECONDS));
			assertEquals(new HashSet<>(Arrays.asList(200, 401)), statuses);
			assertEquals(1, entered.get());
		}
		finally {
			executor.shutdownNow();
		}
	}

	@Test
	void oldPropertiesRetainCustomHeadersPrefixAndAntPathRules() throws Exception {
		ApiSignatureProperties config = ApiSignatureTestFixtures.properties();
		config.setIncludeUrlPattens(Collections.singletonList("/orders/**"));
		config.setExcludeUrlPattens(Collections.singletonList("/orders/open/**"));
		config.setUriPrefix("/legacy");
		config.setTimestampHeader("Partner-Time");
		config.setNonceHeader("Partner-Nonce");
		config.setAccessKeyHeader("Partner-Key");
		config.setSignatureHeader("Partner-Signature");
		config.setNonceTimeout(19);
		config.setNonceTimeoutUnit(TimeUnit.SECONDS);
		ApiSignatureFilter filter = new ApiSignatureFilter(config, ApiSignatureTestFixtures.credentialProvider(),
				(nonce, timeout, unit) -> {
					assertEquals(Long.valueOf(19), timeout);
					assertSame(TimeUnit.SECONDS, unit);
					return true;
				});
		MockHttpServletRequest signed = ApiSignatureTestFixtures.legacyRequest();
		signed.setRequestURI("/orders");
		String[] oldHeaders = { "X-Timestamp", "X-Nonce", "X-Access-Key", "X-Signature" };
		String[] headers = { "Partner-Time", "Partner-Nonce", "Partner-Key", "Partner-Signature" };
		for (int index = 0; index < headers.length; index++) {
			signed.addHeader(headers[index], signed.getHeader(oldHeaders[index]));
			signed.removeHeader(oldHeaders[index]);
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(signed, response, (request, result) -> result.getWriter().write("accepted"));
		assertEquals("accepted", response.getContentAsString());
		for (String path : new String[] { "/orders/open/1", "/other/1" }) {
			MockHttpServletRequest excluded = new MockHttpServletRequest("POST", path);
			MockHttpServletResponse excludedResponse = new MockHttpServletResponse();
			filter.doFilter(excluded, excludedResponse, (request, result) -> {
				assertSame(excluded, request);
				result.getWriter().write("excluded");
			});
			assertEquals("excluded", excludedResponse.getContentAsString());
		}
	}

	@Test
	void emptyBodyAuthenticatesAndPreservesOuterRequestBehavior() throws Exception {
		MockHttpServletRequest original = ApiSignatureTestFixtures.legacyRequest();
		original.setContent(new byte[0]);
		original.removeHeader("X-Signature");
		original.addHeader("X-Signature", "98c49471eae415c994492b41e336915c");
		HttpServletRequest wrapped = new HttpServletRequestWrapper(new RepeatBodyRequestWrapper(original)) {
			@Override
			public String getHeader(String name) {
				return "Outer-Marker".equals(name) ? "preserved" : super.getHeader(name);
			}
		};
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> true);
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(wrapped, response, (request, result) -> {
			assertEquals("preserved", ((HttpServletRequest) request).getHeader("Outer-Marker"));
			assertEquals(-1, request.getInputStream().read());
			result.getWriter().write("accepted");
		});
		assertEquals("accepted", response.getContentAsString());
	}

	@Test
	void selectedHmacProtocolDoesNotFallBackToValidMd5Signature() throws Exception {
		MockHttpServletRequest request = ApiSignatureTestFixtures.hmacRequest();
		request.removeHeader("X-Signature");
		// Python hashlib 独立计算：同一请求及 Base64 密钥文本在旧协议下的签名。
		request.addHeader("X-Signature", "385336a6d2b6d29d8485d4071f2c176e");
		assertRejected(hmacFilter(), request, "invalid signature.");
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "9223372036854775807", "-9223372036854775808" })
	void farPastFutureAndNegativeTimestampsAreRejected(String timestamp) throws Exception {
		MockHttpServletRequest request = ApiSignatureTestFixtures.legacyRequest();
		request.removeHeader("X-Timestamp");
		request.addHeader("X-Timestamp", timestamp);
		assertRejected(new ApiSignatureFilter(new ApiSignatureProperties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> true), request,
				"invalid timestamp.");
	}

	@Test
	void responseWriteFailureAfterBodyReadFailurePropagatesOnce() {
		HttpServletRequest request = new HttpServletRequestWrapper(ApiSignatureTestFixtures.legacyRequest()) {
			@Override
			public ServletInputStream getInputStream() throws IOException {
				throw new IOException("request disconnected");
			}
		};
		AtomicInteger writes = new AtomicInteger();
		UnsupportedEncodingException failure = new UnsupportedEncodingException("response unavailable");
		MockHttpServletResponse response = new MockHttpServletResponse() {
			@Override
			public PrintWriter getWriter() throws UnsupportedEncodingException {
				writes.incrementAndGet();
				throw failure;
			}
		};
		ApiSignatureFilter filter = new ApiSignatureFilter(ApiSignatureTestFixtures.properties(),
				ApiSignatureTestFixtures.credentialProvider(), (nonce, timeout, unit) -> true);
		assertSame(failure, assertThrows(IOException.class,
				() -> filter.doFilter(request, response, (req, res) -> fail("Failed body read entered business"))));
		assertEquals(1, writes.get());
	}

	private static ApiSignatureFilter hmacFilter() {
		ApiSignatureProperties config = ApiSignatureTestFixtures.properties();
		config.setProtocol(SignatureProtocol.HMAC_SHA256);
		return new ApiSignatureFilter(config, key -> new ApiCredential("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
				ApiSignatureTestFixtures.SUBJECT), (nonce, timeout, unit) -> true);
	}

	private static void assertRejected(ApiSignatureFilter filter, ServletRequest request, String message)
			throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, (req, res) -> fail("Rejected request entered business"));
		assertEquals(401, response.getStatus());
		assertTrue(response.getContentAsString().contains(message));
	}

}
