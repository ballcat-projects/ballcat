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

import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * API 验签失败处理器。
 *
 * @author Hccake
 * @since 2.0.0
 */
@FunctionalInterface
public interface ApiSignatureFailureHandler {

	/**
	 * 写入验签失败响应，过滤器随后不再调用后续处理链。
	 * <p>
	 * 实现应支持并发调用。处理器抛出的异常向外传播。
	 * @param request 当前 HTTP 请求
	 * @param response 响应，状态码、响应头和正文由处理器决定
	 * @param reason 非空的验签失败原因
	 * @throws IOException 响应写入失败
	 * @throws ServletException 失败处理异常
	 */
	void onFailure(HttpServletRequest request, HttpServletResponse response, ApiSignatureFailureReason reason)
			throws IOException, ServletException;

}
