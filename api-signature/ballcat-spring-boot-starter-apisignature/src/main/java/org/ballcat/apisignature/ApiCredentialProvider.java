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
 * API 请求签名凭据提供接口。
 *
 * @author Hccake
 * @since 2.0.0
 */
@FunctionalInterface
public interface ApiCredentialProvider {

	/**
	 * 按 AccessKey 获取密钥及关联主体；查询故障应抛出异常，由调用方处理。
	 * @param accessKey 请求携带的访问凭据标识
	 * @return 有效凭据，允许其中的 subject 为 null；没有有效凭据时返回 null
	 */
	ApiCredential getCredential(String accessKey);

}
