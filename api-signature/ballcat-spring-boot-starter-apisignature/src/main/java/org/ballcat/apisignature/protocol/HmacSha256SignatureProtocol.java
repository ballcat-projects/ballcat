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

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.ballcat.apisignature.ApiSignatureException;
import org.springframework.util.Assert;

/**
 * HMAC-SHA256 请求签名协议实现。
 *
 * @author Hccake
 * @since 2.0.0
 */
final class HmacSha256SignatureProtocol implements RequestSignatureProtocol {

	private static final Pattern HTTP_METHOD_PATTERN = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Z-]+");

	private static final Pattern TIMESTAMP_PATTERN = Pattern.compile("[0-9]{13}");

	private static final Pattern NONCE_PATTERN = Pattern.compile("[0-9a-f]{32}");

	private static final Pattern ACCESS_KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");

	private static final Pattern SIGNATURE_PATTERN = Pattern.compile("[0-9a-f]{64}");

	static final HmacSha256SignatureProtocol INSTANCE = new HmacSha256SignatureProtocol();

	private HmacSha256SignatureProtocol() {
	}

	@Override
	public String sign(SignatureInput input, String secretKey) {
		String requestTarget = buildRequestTarget(input);
		validateSigningInput(input, requestTarget);
		return calculateSignature(input, requestTarget, secretKey);
	}

	@Override
	public boolean verify(SignatureInput input, String signature, String secretKey) {
		String requestTarget = buildRequestTarget(input);
		validateSigningInput(input, requestTarget);
		if (!isSignatureFormatValid(signature)) {
			return false;
		}
		String expectedSignature = calculateSignature(input, requestTarget, secretKey);
		return MessageDigest.isEqual(signature.getBytes(StandardCharsets.US_ASCII),
				expectedSignature.getBytes(StandardCharsets.US_ASCII));
	}

	private static String calculateSignature(SignatureInput input, String requestTarget, String secretKey) {
		byte[] keyBytes = decodeKey(secretKey);
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			String bodyHashHex = hex(digest.digest(input.getRequestBody()));
			// 字段间使用 LF 分隔，末尾不追加换行。
			String signingString = String.join("\n", input.getHttpMethod(), requestTarget, bodyHashHex,
					input.getTimestamp(), input.getNonce(), input.getAccessKey());
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
			return hex(mac.doFinal(signingString.getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException ex) {
			throw new ApiSignatureException("无法计算请求签名", ex);
		}
		finally {
			Arrays.fill(keyBytes, (byte) 0);
		}
	}

	private static String buildRequestTarget(SignatureInput input) {
		Assert.notNull(input, "签名输入不能为 null");
		return input.getQueryString() == null ? input.getRequestURI()
				: input.getRequestURI() + "?" + input.getQueryString();
	}

	private void validateSigningInput(SignatureInput input, String requestTarget) {
		Assert.isTrue(matches(HTTP_METHOD_PATTERN, input.getHttpMethod()), "签名字段格式错误：httpMethod");
		if (requestTarget == null || !requestTarget.startsWith("/")
				|| requestTarget.chars().anyMatch(c -> c <= 32 || c == 127 || c == '#')) {
			throw new IllegalArgumentException("签名 URI 必须为不含片段及控制字符的原始路径和查询串");
		}
		Assert.isTrue(isTimestampFormatValid(input.getTimestamp()), "签名字段格式错误：timestamp");
		Assert.isTrue(isNonceFormatValid(input.getNonce()), "签名字段格式错误：nonce");
		Assert.isTrue(isAccessKeyFormatValid(input.getAccessKey()), "签名字段格式错误：accessKey");
		Assert.notNull(input.getRequestBody(), "请求体不能为 null");
	}

	@Override
	public boolean isTimestampFormatValid(String timestamp) {
		return matches(TIMESTAMP_PATTERN, timestamp);
	}

	@Override
	public boolean isNonceFormatValid(String nonce) {
		return matches(NONCE_PATTERN, nonce);
	}

	@Override
	public boolean isAccessKeyFormatValid(String accessKey) {
		return matches(ACCESS_KEY_PATTERN, accessKey);
	}

	@Override
	public boolean isSignatureFormatValid(String signature) {
		return signature != null && SIGNATURE_PATTERN.matcher(signature).matches();
	}

	private static boolean matches(Pattern pattern, String value) {
		return value != null && pattern.matcher(value).matches();
	}

	private static byte[] decodeKey(String secretKey) {
		try {
			byte[] keyBytes = Base64.getDecoder().decode(secretKey);
			// 重新编码可同时核对填充和末尾未使用位，确保密钥只有一种文本表示。
			if (keyBytes.length != 32 || !Base64.getEncoder().encodeToString(keyBytes).equals(secretKey)) {
				Arrays.fill(keyBytes, (byte) 0);
				throw new IllegalArgumentException("签名密钥格式错误");
			}
			return keyBytes;
		}
		catch (IllegalArgumentException | NullPointerException ex) {
			throw new ApiSignatureException("签名密钥必须为规范 Base64 编码的 32 字节", ex);
		}
	}

	private static String hex(byte[] bytes) {
		return String.format(Locale.ROOT, "%064x", new BigInteger(1, bytes));
	}

}
