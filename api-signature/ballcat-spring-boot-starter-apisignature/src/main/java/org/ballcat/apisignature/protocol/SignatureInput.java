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

import lombok.Builder;
import lombok.Getter;

/**
 * 签名计算所需的请求数据。
 *
 * @author Hccake
 * @since 2.0.0
 */
@Getter
@Builder(toBuilder = true)
public final class SignatureInput {

	/**
	 * HTTP 请求方法。
	 */
	private final String httpMethod;

	/**
	 * 参与签名的原始请求路径。网关移除路径前缀时，传入值应包含该前缀。
	 */
	private final String requestURI;

	/**
	 * 原始查询串，保留顺序和编码；null 表示没有问号，空串表示空查询。
	 */
	private final String queryString;

	/**
	 * 实际发送的请求体字节，默认为空数组。签名计算期间不得修改数组内容。
	 */
	@Builder.Default
	private final byte[] requestBody = new byte[0];

	/**
	 * 请求声明的字符编码。
	 */
	private final String characterEncoding;

	/**
	 * 请求时间戳，单位为毫秒。
	 */
	private final String timestamp;

	/**
	 * 请求随机数。
	 */
	private final String nonce;

	/**
	 * 访问凭据标识。
	 */
	private final String accessKey;

}
