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

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;
import org.ballcat.common.model.result.ApiResult;
import org.ballcat.common.util.JsonUtils;

/**
 * 默认 API 验签失败处理器。
 *
 * @author Hccake
 * @since 2.0.0
 */
@Slf4j
public class DefaultApiSignatureFailureHandler implements ApiSignatureFailureHandler {

	@Override
	public void onFailure(HttpServletRequest request, HttpServletResponse response, ApiSignatureFailureReason reason)
			throws IOException {
		String message = getErrorMessage(reason);
		log.warn("api signature verification failed：{}", message);
		ApiResult<Void> result = ApiResult.failed(401, message);
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setContentType("application/json;charset=UTF-8");
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write(JsonUtils.toJson(result));
	}

	private static String getErrorMessage(ApiSignatureFailureReason reason) {
		switch (reason) {
			case INVALID_TIMESTAMP:
				return "invalid timestamp.";
			case INVALID_NONCE:
			case REPLAYED_NONCE:
				return "invalid nonce.";
			case INVALID_ACCESS_KEY:
				return "invalid access key.";
			case INVALID_SIGNATURE:
				return "invalid signature.";
			case INVALID_SECRET_KEY:
				return "invalid secret key.";
			case BODY_READ_FAILED:
			case SIGNATURE_GENERATION_FAILED:
				return "generate signature error.";
			default:
				throw new IllegalArgumentException("未知的验签失败原因：" + reason);
		}
	}

}
