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

package org.ballcat.autoconfigure.apisignature;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import lombok.Data;
import org.ballcat.apisignature.SignatureProtocol;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * API 请求签名配置属性。
 *
 * @author Hccake
 * @since 2.0.0
 */
@Data
@ConfigurationProperties(prefix = "ballcat.api-signature")
public class ApiSignatureProperties {

	/**
	 * 请求签名协议，默认为 MD5。
	 */
	private SignatureProtocol protocol = SignatureProtocol.MD5;

	/**
	 * 需要验签的请求路径规则，使用 Ant 路径模式。
	 */
	private List<String> includeUrlPattens = Collections.singletonList("/**");

	/**
	 * 跳过验签的请求路径规则，优先于包含规则。
	 */
	private List<String> excludeUrlPattens = Collections.emptyList();

	/**
	 * 参与签名的请求路径前缀，用于还原网关转发时移除的路径前缀。
	 */
	private String uriPrefix;

	/**
	 * 签名请求头名称。
	 */
	private String signatureHeader = "X-Signature";

	/**
	 * 时间戳请求头名称。
	 */
	private String timestampHeader = "X-Timestamp";

	/**
	 * Nonce 请求头名称。
	 */
	private String nonceHeader = "X-Nonce";

	/**
	 * 访问凭据标识请求头名称。
	 */
	private String accessKeyHeader = "X-Access-Key";

	/**
	 * 请求时间与服务器时间允许的最大偏差，单位为毫秒。
	 */
	private long timestampDiffThreshold = 5 * 60 * 1000L;

	/**
	 * Nonce 保存时长，单位由 {@link #nonceTimeoutUnit} 指定。
	 */
	private long nonceTimeout = 15 * 60 * 1000L;

	/**
	 * Nonce 保存时长的单位，默认为毫秒。
	 */
	private TimeUnit nonceTimeoutUnit = TimeUnit.MILLISECONDS;

}
