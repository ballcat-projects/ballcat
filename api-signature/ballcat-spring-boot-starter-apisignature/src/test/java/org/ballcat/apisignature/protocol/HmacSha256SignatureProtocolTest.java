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

import java.nio.charset.StandardCharsets;

import org.ballcat.apisignature.ApiSignatureException;
import org.ballcat.apisignature.SignatureProtocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HmacSha256SignatureProtocolTest {

	private static final RequestSignatureProtocol PROTOCOL = RequestSignatureProtocol
		.forProtocol(SignatureProtocol.HMAC_SHA256);

	private static final String KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";

	@Test
	void signsPublishedCgpProtocolVector() {
		assertEquals("c2bb1d37ff73d6a2bfb043ca3620dfb29b8756c6b586556d99d7ad94f97df8a6",
				PROTOCOL.sign(example().build(), KEY));
	}

	@Test
	void hashesEmptyWhitespaceUnicodeAndBinaryBodiesWithoutConversion() {
		// 除 CGP 示例外的固定向量由 Python hashlib 和 hmac 独立计算。
		assertEquals("6e89e2fe1c45345f71c29b7bbf3ff81240fa457bc519e3fe5e5de11345b12920",
				PROTOCOL.sign(example().requestBody(new byte[0]).build(), KEY));
		assertEquals("b8aaaf00477bcbf2869f8eef734018a3127d2ffd15b05329bd86c2a617eeb183",
				PROTOCOL.sign(example().requestBody(" ".getBytes(StandardCharsets.UTF_8)).build(), KEY));
		assertEquals("b9544b5adabbfeedcbe73f0922c883dfe7ba9929d225cb80c5e770ddfe10a7d3",
				PROTOCOL.sign(example().requestBody("\n".getBytes(StandardCharsets.UTF_8)).build(), KEY));
		assertEquals("369221eb21280fffa9fc5a526cd288fb65aef9d88568d3157c4d1c22b85be9c8",
				PROTOCOL.sign(example().requestBody("中文".getBytes(StandardCharsets.UTF_8)).build(), KEY));
		assertEquals("5d6939594bd3319ee88fd180fd3ff62dba1d1ad48e3ae12f5b643974fcdd2e49",
				PROTOCOL.sign(example().requestBody(new byte[] { 0, (byte) 255, (byte) 128, 13, 10 }).build(), KEY));
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().requestBody(null).build(), KEY));
	}

	@ParameterizedTest
	@CsvSource({ ", 6791106efbeb7fe8f617f027d362125e7389c7ac84a85941a3c4f01fee73f5ba",
			"'', 7537b1b148fa24f3260196bd54809156e6c0e0cdfc0e1b0c7aadb533dd52a2e7",
			"a=1&b=2, 68b02033b6ade7fa2aac19f9a83c5e38eef3573bd47d84639fd9c185eab3a124",
			"b=2&a=1, 2c90f3886ec241527e1239d81826d6cc9c9818a1237e0cac080e25069b31db47",
			"q=%2F, 3b321349b365886f4caa65039ae46af1a36805806a5cb598e9ea3466d8a1a36c",
			"q=/, 8620ef3c30ba9b1c0f216c82a0d64bef4e354fe345bd3f2f142e3803e5e63652" })
	void preservesQueryPresenceOrderAndEncoding(String query, String expected) {
		assertEquals(expected, PROTOCOL.sign(example().queryString(query).build(), KEY));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "not-base64", "AA==", "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHg==",
			"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8g", "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8",
			"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh9=", "__________________________________________8=",
			"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=\n" })
	void rejectsKeysOutsideCanonicalBase64Encoded32Bytes(String key) {
		assertThrows(ApiSignatureException.class, () -> PROTOCOL.sign(example().build(), key));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "post", "Post", "POST GET", "POST\n", "PO/ST", "方法" })
	void rejectsInvalidHttpMethods(String method) {
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().httpMethod(method).build(), KEY));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "api/orders", "https://example.com/api/orders", "/a b", "/a#b", "/a\n", "/a\t",
			"/a\u007f" })
	void rejectsInvalidRequestPaths(String uri) {
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().requestURI(uri).build(), KEY));
	}

	@ParameterizedTest
	@ValueSource(strings = { "a= ", "a=#b", "a=\n", "a=\t", "a=\u007f" })
	void rejectsControlCharactersAndFragmentsInQueries(String query) {
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().queryString(query).build(), KEY));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "179392320000", "17939232000000", "-793923200000", "179392320000x", "１７９３９２３２０００００",
			"1793923200000\n" })
	void rejectsInvalidTimestamps(String timestamp) {
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().timestamp(timestamp).build(), KEY));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "00112233445566778899AABBCCDDEEFF", "00112233445566778899aabbccddeef",
			"00112233445566778899aabbccddeeff0", "00112233445566778899aabbccddeefg",
			"00112233445566778899aabbccddeeff\n" })
	void rejectsInvalidNonces(String nonce) {
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().nonce(nonce).build(), KEY));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "key value", "key.value", "中文", "key\n",
			"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" })
	void rejectsInvalidAccessKeys(String accessKey) {
		assertThrows(IllegalArgumentException.class, () -> PROTOCOL.sign(example().accessKey(accessKey).build(), KEY));
	}

	@Test
	void encodesUnicodeSigningFieldsAsUtf8() {
		assertEquals("f1cec9057f41a45a302b8e16124bb171a2b06c3ad7daacb5c178f16d14ec9f59",
				PROTOCOL.sign(example().requestURI("/中文/订单").queryString("内容=中文").build(), KEY));
	}

	@Test
	void acceptsProtocolFieldBoundariesAndExtensionMethods() {
		assertEquals("ccce19c17f2bfd0d231739dafe0e3fa4441819e0ddcfcf4de993c2223ee86347",
				PROTOCOL.sign(example().httpMethod("!#$%&'*+.^_`|~0123456789AZ-")
					.accessKey("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
					.nonce("00000000000000000000000000000000")
					.timestamp("0000000000000")
					.build(), KEY));
		assertEquals("eaab0e50001fee4660bbf24bf92ded141fe76c4a9ed714f374966813af5fd795", PROTOCOL.sign(
				example().accessKey("a").nonce("ffffffffffffffffffffffffffffffff").timestamp("9999999999999").build(),
				KEY));
	}

	private static SignatureInput.SignatureInputBuilder example() {
		return SignatureInput.builder()
			.httpMethod("POST")
			.requestURI("/api/orders")
			.queryString("source=partner")
			.requestBody("{\"orderId\":\"TEST-001\",\"amount\":100}".getBytes(StandardCharsets.UTF_8))
			.timestamp("1793923200000")
			.nonce("00112233445566778899aabbccddeeff")
			.accessKey("partner_a_test");
	}

}
