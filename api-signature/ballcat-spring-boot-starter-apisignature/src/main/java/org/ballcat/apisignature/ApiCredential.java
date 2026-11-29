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

import lombok.Getter;

/**
 * API 请求签名凭据。
 *
 * @author Hccake
 * @since 2.0.0
 */
@Getter
public final class ApiCredential {

	private final String secretKey;

	private final Object subject;

	/**
	 * 创建签名凭据。
	 * @param secretKey 当前签名协议使用的密钥
	 * @param subject 通过验签后供业务读取的主体，仅需验签时可以为 null
	 */
	public ApiCredential(String secretKey, Object subject) {
		this.secretKey = secretKey;
		this.subject = subject;
	}

}
