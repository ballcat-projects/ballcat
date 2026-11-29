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
 * API 请求签名凭据查询接口。
 *
 * @author Hccake
 * @since 2.0.0
 * @deprecated 请实现 {@link ApiCredentialProvider}，按 AccessKey 一次返回密钥及主体。
 */
@Deprecated
public interface ApiKeyManager {

	/**
	 * 根据访问凭据标识查询关联主体。
	 * @param accessKey 访问凭据标识
	 * @return 关联主体；未找到时返回 null
	 */
	Object getSubject(String accessKey);

	/**
	 * 根据关联主体查询签名密钥。
	 * @param subject 关联主体
	 * @return 签名密钥；未找到时返回 null
	 */
	String getSecretKey(Object subject);

}
