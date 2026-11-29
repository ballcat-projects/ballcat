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

package org.ballcat.apisignature.protocol;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.ballcat.apisignature.ApiSignatureException;
import org.ballcat.apisignature.SignatureProtocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestSignatureProtocolTest {

	private static final String HMAC_KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";

	@Test
	void rejectsMissingProtocol() {
		assertThrows(IllegalArgumentException.class, () -> RequestSignatureProtocol.forProtocol(null));
	}

	@ParameterizedTest
	@EnumSource(SignatureProtocol.class)
	void rejectsMissingInputAndBody(SignatureProtocol protocol) {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocol);
		assertThrows(IllegalArgumentException.class, () -> signatureProtocol.sign(null, HMAC_KEY));
		assertThrows(IllegalArgumentException.class,
				() -> signatureProtocol.sign(input().requestBody(null).build(), HMAC_KEY));
	}

	@ParameterizedTest
	@EnumSource(SignatureProtocol.class)
	void omittedBodySignsAsEmptyBytes(SignatureProtocol protocol) {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocol);
		assertEquals(signatureProtocol.sign(input().requestBody(new byte[0]).build(), HMAC_KEY),
				signatureProtocol.sign(input().build(), HMAC_KEY));
	}

	@Test
	void md5DecodesDeclaredCharsetAndFallsBackToPlatformCharset() {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(SignatureProtocol.MD5);
		String body = "中文正文";
		String expected = signatureProtocol.sign(
				input().requestBody(body.getBytes(StandardCharsets.UTF_8)).characterEncoding("UTF-8").build(),
				"secret");
		assertEquals(expected, signatureProtocol.sign(
				input().requestBody(body.getBytes(Charset.forName("GBK"))).characterEncoding("GBK").build(), "secret"));
		assertEquals(expected,
				signatureProtocol.sign(input().requestBody(body.getBytes(Charset.defaultCharset())).build(), "secret"));
		assertThrows(ApiSignatureException.class,
				() -> signatureProtocol.sign(input().characterEncoding("unavailable-charset").build(), "secret"));
	}

	@Test
	void hmacIgnoresDeclaredCharset() {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol
			.forProtocol(SignatureProtocol.HMAC_SHA256);
		SignatureInput original = input().requestBody(new byte[] { 0, (byte) 255 }).build();
		assertEquals(signatureProtocol.sign(original, HMAC_KEY), signatureProtocol
			.sign(original.toBuilder().characterEncoding("unavailable-charset").build(), HMAC_KEY));
	}

	@ParameterizedTest
	@CsvSource({ "MD5, first-key, second-key, deebe367df7ebabc5caaadc951228866, 6ad982a020b46e22a800e7791137d1a9",
			"HMAC_SHA256, AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=, Hx4dHBsaGRgXFhUUExIREA8ODQwLCgkIBwYFBAMCAQA=, c2bb1d37ff73d6a2bfb043ca3620dfb29b8756c6b586556d99d7ad94f97df8a6, f439446444565f20f6c4ee17c9d7f5f4c5b35083dba354e73ad65a396b486268" })
	void sharedProtocolKeepsConcurrentRequestsAndKeysIndependent(SignatureProtocol protocol, String firstKey,
			String secondKey, String firstExpected, String secondExpected) throws Exception {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocol);
		SignatureInput input = input()
			.requestBody("{\"orderId\":\"TEST-001\",\"amount\":100}".getBytes(StandardCharsets.UTF_8))
			.build();
		SignatureInput otherInput = input.toBuilder().queryString(null).requestBody(new byte[0]).build();
		// 固定结果由 Python hashlib 和 hmac 独立计算。
		List<Callable<String>> tasks = new ArrayList<>();
		for (int index = 0; index < 40; index++) {
			final String key = index % 2 == 0 ? firstKey : secondKey;
			final SignatureInput request = index % 2 == 0 ? input : otherInput;
			tasks.add(() -> {
				String signature = signatureProtocol.sign(request, key);
				assertTrue(signatureProtocol.verify(request, signature, key));
				return signature;
			});
		}
		ExecutorService executor = Executors.newFixedThreadPool(4);
		try {
			List<Future<String>> results = executor.invokeAll(tasks, 10, TimeUnit.SECONDS);
			for (int index = 0; index < results.size(); index++) {
				assertEquals(index % 2 == 0 ? firstExpected : secondExpected, results.get(index).get());
			}
			assertEquals(firstExpected, signatureProtocol.sign(input, firstKey));
		}
		finally {
			executor.shutdownNow();
		}
	}

	private static SignatureInput.SignatureInputBuilder input() {
		return SignatureInput.builder()
			.httpMethod("POST")
			.requestURI("/api/orders")
			.queryString("source=partner")
			.timestamp("1793923200000")
			.nonce("00112233445566778899aabbccddeeff")
			.accessKey("partner_a_test");
	}

	@ParameterizedTest
	@CsvSource({ "MD5, first-key, deebe367df7ebabc5caaadc951228866",
			"HMAC_SHA256, AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=, c2bb1d37ff73d6a2bfb043ca3620dfb29b8756c6b586556d99d7ad94f97df8a6" })
	void signsAndVerifiesTheSameInputWithoutServlet(SignatureProtocol protocol, String key, String expected) {
		SignatureInput input = verificationInput();
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocol);
		// 固定结果使用独立计算的协议向量。
		assertEquals(expected, signatureProtocol.sign(input, key));
		assertTrue(signatureProtocol.verify(input, expected, key));
		assertEquals(protocol == SignatureProtocol.MD5,
				signatureProtocol.verify(input, expected.toUpperCase(Locale.ROOT), key));
		assertFalse(signatureProtocol.verify(input.toBuilder().requestBody(new byte[0]).build(), expected, key));
		assertFalse(signatureProtocol.verify(input.toBuilder().queryString("source=changed").build(), expected, key));
	}

	@ParameterizedTest
	@EnumSource(SignatureProtocol.class)
	void verificationRejectsMissingInputAndBody(SignatureProtocol protocol) {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocol);
		String key = protocol == SignatureProtocol.MD5 ? "first-key" : "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
		String signature = signatureProtocol.sign(verificationInput(), key);
		assertThrows(IllegalArgumentException.class, () -> signatureProtocol.verify(null, signature, key));
		assertThrows(IllegalArgumentException.class, () -> signatureProtocol
			.verify(verificationInput().toBuilder().requestBody(null).build(), signature, key));
	}

	@ParameterizedTest
	@EnumSource(SignatureProtocol.class)
	void missingOrMalformedSignatureDoesNotMatch(SignatureProtocol protocol) {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocol);
		String key = protocol == SignatureProtocol.MD5 ? "first-key" : "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
		for (String signature : new String[] { null, "", " ", "invalid", "签名" }) {
			assertFalse(signatureProtocol.verify(verificationInput(), signature, key));
		}
	}

	@Test
	void hmacVerificationRetainsFieldAndKeyValidation() {
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol
			.forProtocol(SignatureProtocol.HMAC_SHA256);
		String key = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
		String signature = "c2bb1d37ff73d6a2bfb043ca3620dfb29b8756c6b586556d99d7ad94f97df8a6";
		assertThrows(IllegalArgumentException.class, () -> signatureProtocol
			.verify(verificationInput().toBuilder().timestamp("invalid").build(), signature, key));
		assertThrows(IllegalArgumentException.class, () -> signatureProtocol
			.verify(verificationInput().toBuilder().nonce("invalid").build(), signature, key));
		assertThrows(IllegalArgumentException.class, () -> signatureProtocol
			.verify(verificationInput().toBuilder().accessKey("invalid key").build(), signature, key));
		assertThrows(ApiSignatureException.class,
				() -> signatureProtocol.verify(verificationInput(), signature, "invalid key"));
	}

	private static SignatureInput verificationInput() {
		return input().requestBody("{\"orderId\":\"TEST-001\",\"amount\":100}".getBytes(StandardCharsets.UTF_8))
			.characterEncoding(StandardCharsets.UTF_8.name())
			.build();
	}

}
