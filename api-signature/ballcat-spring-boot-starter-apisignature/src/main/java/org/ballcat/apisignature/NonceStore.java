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

import java.util.concurrent.TimeUnit;

/**
 * 请求随机数（Nonce）的存储接口。
 *
 * @author hccake
 * @since 2.0.0
 */
public interface NonceStore {

	/**
	 * 原子保存 Nonce 并设置有效期，用于防止请求重放。
	 * <p>
	 * 判断是否存在、写入和设置有效期须原子完成；已存在的记录不续期。存储故障或结果不确定时应抛出异常。
	 * @param nonce 请求随机数
	 * @param timeout 保存时长
	 * @param timeUnit 保存时长的单位
	 * @return 保存成功返回 true，Nonce 已存在返回 false
	 */
	boolean storeIfAbsent(String nonce, Long timeout, TimeUnit timeUnit);

}
