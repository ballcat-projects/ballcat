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

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import org.ballcat.apisignature.SignatureProtocol;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Md5SignatureProtocolTest {

	private static final RequestSignatureProtocol PROTOCOL = RequestSignatureProtocol
		.forProtocol(SignatureProtocol.MD5);

	@ParameterizedTest
	@CsvSource({
			"UTF-8, da0024616a47b0d72956eda55d03454a|ce218659ae02e43584ec0d75a8e625c1|82263dfcb3fabb0b40f6d7337d7b8c56|f5fb7dfec114fc05b5b080df75d720e8|5f224a94f858abaccc8bab8f9003fc49",
			"GBK, 4fdc25a375d51d1556915eefbf75725c|2e3e0c3b3191749ff461253d78bbc900|6f29cf186a6a61199b372573cae9c4f6|1c5ab051309993634c19a1ade4c21e01|1df2771c61eaba3718d75f8d7d533f1e" })
	void preservesLegacyVectorsInDifferentDefaultCharsets(String charset, String expected) throws Exception {
		// 固定向量由 Python hashlib 独立计算；子 JVM 使默认字符集真实生效。
		Process process = new ProcessBuilder(Paths.get(System.getProperty("java.home"), "bin", "java").toString(),
				"-Dfile.encoding=" + charset, "-cp", System.getProperty("java.class.path"),
				Md5SignatureProtocolTest.class.getName())
			.redirectErrorStream(true)
			.start();
		try {
			assertTrue(process.waitFor(10, TimeUnit.SECONDS), "向量子进程应及时结束");
			StringBuilder output = new StringBuilder();
			try (BufferedReader reader = new BufferedReader(
					new InputStreamReader(process.getInputStream(), StandardCharsets.US_ASCII))) {
				String line;
				while ((line = reader.readLine()) != null) {
					if (line.startsWith("VECTORS=")) {
						output.append(line.substring("VECTORS=".length()));
					}
				}
			}
			assertEquals(0, process.exitValue());
			assertEquals(expected, output.toString());
		}
		finally {
			process.destroyForcibly();
		}
	}

	public static void main(String[] args) {
		String plain = PROTOCOL.sign(example().build(), "原文密钥");
		for (String blank : new String[] { "", " ", "\t\n" }) {
			if (!plain.equals(PROTOCOL.sign(
					example().queryString(blank).requestBody(blank.getBytes(StandardCharsets.UTF_8)).build(),
					"原文密钥"))) {
				throw new IllegalStateException("旧协议的空白查询及正文处理发生变化");
			}
		}
		System.out.println("VECTORS=" + String.join("|", PROTOCOL.sign(
				example().queryString("a=1&b=2").requestBody("{name: '张三'}".getBytes(StandardCharsets.UTF_8)).build(),
				"原文密钥"), plain, PROTOCOL.sign(example().queryString("b=2&a=1").build(), "原文密钥"),
				PROTOCOL.sign(example().requestURI("/gateway/api/v1/test").build(), "原文密钥"),
				PROTOCOL.sign(example().httpMethod("post").build(), "原文密钥")));
	}

	private static SignatureInput.SignatureInputBuilder example() {
		return SignatureInput.builder()
			.httpMethod("POST")
			.requestURI("/api/v1/test")
			.characterEncoding(StandardCharsets.UTF_8.name())
			.timestamp("1700000000000")
			.nonce("MixedCaseNonce")
			.accessKey("legacy-access");
	}

}
