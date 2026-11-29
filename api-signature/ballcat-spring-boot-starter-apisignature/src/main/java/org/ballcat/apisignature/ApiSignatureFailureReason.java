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

/**
 * API 验签失败原因。
 *
 * @author Hccake
 * @since 2.0.0
 */
public enum ApiSignatureFailureReason {

	/**
	 * 时间戳无效或超出允许偏差。
	 */
	INVALID_TIMESTAMP,

	/**
	 * Nonce 请求头缺失、重复或格式无效。
	 */
	INVALID_NONCE,

	/**
	 * 访问凭据标识无效或凭据不存在。
	 */
	INVALID_ACCESS_KEY,

	/**
	 * 签名请求头无效或签名不匹配。
	 */
	INVALID_SIGNATURE,

	/**
	 * 密钥为空。
	 */
	INVALID_SECRET_KEY,

	/**
	 * 请求体读取或请求包装失败。
	 */
	BODY_READ_FAILED,

	/**
	 * 签名计算失败。
	 */
	SIGNATURE_GENERATION_FAILED,

	/**
	 * Nonce 已使用。
	 */
	REPLAYED_NONCE

}
