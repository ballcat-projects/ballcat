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

import org.ballcat.apisignature.ApiSignatureException;
import org.ballcat.apisignature.SignatureProtocol;
import org.springframework.util.Assert;

/**
 * 请求签名协议接口。
 *
 * @author Hccake
 * @since 2.0.0
 */
public interface RequestSignatureProtocol {

	/**
	 * 获取指定协议的无状态实现，可复用并支持并发调用。
	 * @param protocol 协议标识
	 * @return 对应的协议实现
	 * @throws IllegalArgumentException 协议为 null
	 */
	static RequestSignatureProtocol forProtocol(SignatureProtocol protocol) {
		Assert.notNull(protocol, "protocol 不能为 null");
		switch (protocol) {
			case MD5:
				return Md5SignatureProtocol.INSTANCE;
			case HMAC_SHA256:
				return HmacSha256SignatureProtocol.INSTANCE;
			default:
				throw new IllegalArgumentException("不支持的签名协议：" + protocol);
		}
	}

	/**
	 * 根据请求数据和密钥生成签名。
	 * @param input 实际发送的请求数据，请求体不能为 null
	 * @param secretKey MD5 使用原文密钥；HMAC-SHA256 使用32字节密钥的标准 Base64 编码，包含所需填充
	 * @return 小写十六进制签名，MD5 为32个字符，HMAC-SHA256 为64个字符
	 * @throws IllegalArgumentException 请求数据不符合所选协议的签名输入要求，或 MD5 密钥为 null
	 * @throws ApiSignatureException 密钥格式错误、请求体编码无效或签名计算失败
	 */
	String sign(SignatureInput input, String secretKey);

	/**
	 * 计算请求签名并与收到的签名比较。
	 * <p>
	 * 在请求数据和密钥有效的前提下，收到的签名为空、格式无效或不匹配时返回 false。 时间有效性和 Nonce 防重放由调用方检查。
	 * @param input 参与签名的请求数据
	 * @param signature 收到的签名
	 * @param secretKey 当前协议使用的密钥
	 * @return 签名格式有效且匹配时返回 true
	 * @throws IllegalArgumentException 请求数据不符合所选协议的签名输入要求，或 MD5 密钥为 null
	 * @throws ApiSignatureException 密钥格式错误、请求体编码无效或签名计算失败
	 */
	boolean verify(SignatureInput input, String signature, String secretKey);

	/**
	 * 检查时间戳格式。
	 * @return 格式符合当前协议时返回 true，null 返回 false
	 */
	boolean isTimestampFormatValid(String timestamp);

	/**
	 * 检查 Nonce 格式。
	 * @return 格式符合当前协议时返回 true，null 返回 false
	 */
	boolean isNonceFormatValid(String nonce);

	/**
	 * 检查访问凭据标识的格式。
	 * @return 格式符合当前协议时返回 true，null 返回 false
	 */
	boolean isAccessKeyFormatValid(String accessKey);

	/**
	 * 检查收到的签名格式。MD5 仅要求非空，HMAC-SHA256 要求64个小写十六进制字符。
	 * @return 格式符合当前协议时返回 true，null 返回 false
	 */
	boolean isSignatureFormatValid(String signature);

}
