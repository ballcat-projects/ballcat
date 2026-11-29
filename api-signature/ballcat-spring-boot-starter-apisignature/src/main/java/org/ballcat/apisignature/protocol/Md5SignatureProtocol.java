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

import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.ballcat.apisignature.ApiSignatureException;
import org.springframework.util.Assert;
import org.springframework.util.DigestUtils;

/**
 * MD5 请求签名协议实现。
 *
 * @author Hccake
 * @since 2.0.0
 */
final class Md5SignatureProtocol implements RequestSignatureProtocol {

	static final Md5SignatureProtocol INSTANCE = new Md5SignatureProtocol();

	private Md5SignatureProtocol() {
	}

	@Override
	public String sign(SignatureInput input, String secretKey) {
		validateSigningInput(input, secretKey);
		return calculateSignature(input, secretKey);
	}

	@Override
	public boolean verify(SignatureInput input, String signature, String secretKey) {
		validateSigningInput(input, secretKey);
		if (!isSignatureFormatValid(signature)) {
			return false;
		}
		String expectedSignature = calculateSignature(input, secretKey);
		String normalizedSignature = signature.toLowerCase(Locale.ROOT);
		return MessageDigest.isEqual(normalizedSignature.getBytes(StandardCharsets.US_ASCII),
				expectedSignature.getBytes(StandardCharsets.US_ASCII));
	}

	private static void validateSigningInput(SignatureInput input, String secretKey) {
		Assert.notNull(input, "签名输入不能为 null");
		Assert.notNull(input.getHttpMethod(), "Http Method 不能为 null");
		Assert.notNull(input.getRequestURI(), "Request URI 不能为 null");
		Assert.notNull(input.getTimestamp(), "timestamp 不能为 null");
		Assert.notNull(input.getNonce(), "nonce 不能为 null");
		Assert.notNull(input.getAccessKey(), "Access Key 不能为 null");
		Assert.notNull(input.getRequestBody(), "请求体不能为 null");
		Assert.notNull(secretKey, "Secret Key 不能为 null");
	}

	private static String calculateSignature(SignatureInput input, String secretKey) {
		String payload = decodeBody(input);
		StringBuilder signingString = new StringBuilder().append(input.getHttpMethod())
			.append('#')
			.append(input.getRequestURI());
		// 旧协议忽略空白查询串和空白正文。
		if (StringUtils.isNotBlank(input.getQueryString())) {
			signingString.append('?').append(input.getQueryString());
		}
		signingString.append('#');
		if (StringUtils.isNotBlank(payload)) {
			signingString.append(payload).append('#');
		}
		signingString.append(input.getTimestamp())
			.append('#')
			.append(input.getNonce())
			.append('#')
			.append(input.getAccessKey())
			.append('#')
			.append(secretKey);
		// 签名原文按平台默认字符集编码，与请求体声明的编码无关。
		return DigestUtils.md5DigestAsHex(signingString.toString().getBytes(Charset.defaultCharset()));
	}

	@Override
	public boolean isTimestampFormatValid(String timestamp) {
		return StringUtils.isNumeric(timestamp);
	}

	@Override
	public boolean isNonceFormatValid(String nonce) {
		return nonce != null && nonce.length() == 32;
	}

	@Override
	public boolean isAccessKeyFormatValid(String accessKey) {
		return StringUtils.isNotEmpty(accessKey);
	}

	@Override
	public boolean isSignatureFormatValid(String signature) {
		return StringUtils.isNotEmpty(signature);
	}

	private static String decodeBody(SignatureInput input) {
		if (input.getCharacterEncoding() == null) {
			return new String(input.getRequestBody(), Charset.defaultCharset());
		}
		try {
			return new String(input.getRequestBody(), input.getCharacterEncoding());
		}
		catch (UnsupportedEncodingException ex) {
			throw new ApiSignatureException("请求体字符编码无效", ex);
		}
	}

}
