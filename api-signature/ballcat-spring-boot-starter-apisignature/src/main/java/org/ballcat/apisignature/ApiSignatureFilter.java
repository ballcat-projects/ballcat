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
import java.util.Enumeration;
import java.util.concurrent.TimeUnit;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.ballcat.apisignature.protocol.RequestSignatureProtocol;
import org.ballcat.apisignature.protocol.SignatureInput;
import org.ballcat.autoconfigure.apisignature.ApiSignatureProperties;
import org.ballcat.web.util.RepeatBodyRequestWrapper;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.Assert;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * API 验签过滤器。
 *
 * @author hccake
 * @since 2.0.0
 */
@Slf4j
public class ApiSignatureFilter extends OncePerRequestFilter {

	private static final AntPathMatcher ANT_PATH_MATCHER = new AntPathMatcher();

	private static final UrlPathHelper URL_PATH_HELPER = new UrlPathHelper();

	private final ApiSignatureProperties config;

	private final NonceStore nonceStore;

	private final ApiCredentialProvider credentialProvider;

	private ApiSignatureFailureHandler failureHandler = new DefaultApiSignatureFailureHandler();

	/**
	 * 创建 API 验签过滤器。
	 * @param config 请求签名配置
	 * @param credentialProvider 凭据提供者，返回的凭据允许不关联主体
	 * @param nonceStore Nonce 存储，不能为 null
	 */
	public ApiSignatureFilter(ApiSignatureProperties config, ApiCredentialProvider credentialProvider,
			NonceStore nonceStore) {
		Assert.notNull(config.getProtocol(), "protocol 不能为 null");
		Assert.notNull(credentialProvider, "credentialProvider 不能为 null");
		Assert.notNull(nonceStore, "nonceStore 不能为 null");
		this.config = config;
		this.credentialProvider = credentialProvider;
		this.nonceStore = nonceStore;
	}

	/**
	 * 设置验签失败处理器，应在过滤器开始处理请求前配置。
	 * @param failureHandler 失败处理器，不能为 null
	 */
	public void setFailureHandler(ApiSignatureFailureHandler failureHandler) {
		Assert.notNull(failureHandler, "failureHandler 不能为 null");
		this.failureHandler = failureHandler;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {

		if (!requiresSignature(request)) {
			filterChain.doFilter(request, response);
			return;
		}

		SignatureProtocol protocolType = this.config.getProtocol();
		RequestSignatureProtocol signatureProtocol = RequestSignatureProtocol.forProtocol(protocolType);
		// 字段格式由协议确定，时间偏差统一按配置检查。
		String timestamp = getSingleHeader(request, this.config.getTimestampHeader());
		if (!signatureProtocol.isTimestampFormatValid(timestamp) || !isTimestampWithinAllowedRange(timestamp)) {
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.INVALID_TIMESTAMP);
			return;
		}

		String nonce = getSingleHeader(request, this.config.getNonceHeader());
		if (!signatureProtocol.isNonceFormatValid(nonce)) {
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.INVALID_NONCE);
			return;
		}

		String accessKey = getSingleHeader(request, this.config.getAccessKeyHeader());
		if (!signatureProtocol.isAccessKeyFormatValid(accessKey)) {
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.INVALID_ACCESS_KEY);
			return;
		}

		String signature = getSingleHeader(request, this.config.getSignatureHeader());
		if (!signatureProtocol.isSignatureFormatValid(signature)) {
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.INVALID_SIGNATURE);
			return;
		}

		ApiCredential credential = resolveCredentialOrReject(accessKey, request, response);
		if (credential == null) {
			return;
		}

		String requestURI = request.getRequestURI();
		String queryString = request.getQueryString();
		String uriPrefix = this.config.getUriPrefix();
		if (uriPrefix != null) {
			requestURI = uriPrefix + requestURI;
		}

		RepeatBodyRequestWrapper wrappedRequest = readRequestBodyOrReject(request, response);
		if (wrappedRequest == null) {
			return;
		}

		boolean signatureMatches;
		try {
			SignatureInput input = SignatureInput.builder()
				.httpMethod(wrappedRequest.getMethod())
				.requestURI(requestURI)
				.queryString(queryString)
				.requestBody(wrappedRequest.getBodyByteArray())
				.characterEncoding(wrappedRequest.getCharacterEncoding())
				.timestamp(timestamp)
				.nonce(nonce)
				.accessKey(accessKey)
				.build();
			signatureMatches = signatureProtocol.verify(input, signature, credential.getSecretKey());
		}
		catch (Exception ex) {
			log.error("generate signature error", ex);
			this.failureHandler.onFailure(wrappedRequest, response,
					ApiSignatureFailureReason.SIGNATURE_GENERATION_FAILED);
			return;
		}

		if (!signatureMatches) {
			this.failureHandler.onFailure(wrappedRequest, response, ApiSignatureFailureReason.INVALID_SIGNATURE);
			return;
		}

		// 验签通过后保存 Nonce；业务处理失败时也保留记录，防止请求被重复执行。
		if (!storeNonceIfAbsent(nonce)) {
			this.failureHandler.onFailure(wrappedRequest, response, ApiSignatureFailureReason.REPLAYED_NONCE);
			return;
		}

		doFilterWithSubject(wrappedRequest, response, filterChain, credential.getSubject());
	}

	/**
	 * 原子保存 Nonce，用于防止请求重放。
	 * @param nonce 请求随机数
	 * @return 保存成功返回 true，Nonce 已存在返回 false
	 */
	private boolean storeNonceIfAbsent(String nonce) {
		long nonceTimeout = this.config.getNonceTimeout();
		TimeUnit nonceTimeoutUnit = this.config.getNonceTimeoutUnit();
		return this.nonceStore.storeIfAbsent(nonce, nonceTimeout, nonceTimeoutUnit);
	}

	private boolean requiresSignature(HttpServletRequest request) {
		String path = URL_PATH_HELPER.getLookupPathForRequest(request);
		if (this.config.getExcludeUrlPattens().stream().anyMatch(pattern -> ANT_PATH_MATCHER.match(pattern, path))) {
			return false;
		}
		return this.config.getIncludeUrlPattens().stream().anyMatch(pattern -> ANT_PATH_MATCHER.match(pattern, path));
	}

	/**
	 * 查询并检查签名凭据。
	 * @return 密钥非空的凭据；已调用失败处理器时返回 null
	 */
	private ApiCredential resolveCredentialOrReject(String accessKey, HttpServletRequest request,
			HttpServletResponse response) throws IOException, ServletException {
		ApiCredential credential = this.credentialProvider.getCredential(accessKey);
		if (credential == null) {
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.INVALID_ACCESS_KEY);
			return null;
		}
		String secretKey = credential.getSecretKey();

		if (StringUtils.isEmpty(secretKey)) {
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.INVALID_SECRET_KEY);
			return null;
		}

		return credential;
	}

	/**
	 * 读取请求体，失败时交由失败处理器处理。
	 * @return 可重复读取请求体的包装器；已拒绝请求时返回 null
	 */
	private RepeatBodyRequestWrapper readRequestBodyOrReject(HttpServletRequest request, HttpServletResponse response)
			throws IOException, ServletException {
		RepeatBodyRequestWrapper wrappedRequest;
		try {
			wrappedRequest = request instanceof RepeatBodyRequestWrapper ? (RepeatBodyRequestWrapper) request
					: new RepeatBodyRequestWrapper(request);
		}
		catch (Exception ex) {
			log.error("read request body error", ex);
			this.failureHandler.onFailure(request, response, ApiSignatureFailureReason.BODY_READ_FAILED);
			return null;
		}
		if (wrappedRequest.isBodyReadFailed()) {
			this.failureHandler.onFailure(wrappedRequest, response, ApiSignatureFailureReason.BODY_READ_FAILED);
			return null;
		}
		return wrappedRequest;
	}

	private static void doFilterWithSubject(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain, Object subject) throws IOException, ServletException {
		try {
			SubjectHolder.setSubject(subject);
			filterChain.doFilter(request, response);
		}
		finally {
			SubjectHolder.clear();
		}
	}

	private boolean isTimestampWithinAllowedRange(String timestamp) {
		try {
			long difference = Math.subtractExact(System.currentTimeMillis(), Long.parseLong(timestamp));
			return difference != Long.MIN_VALUE && Math.abs(difference) <= this.config.getTimestampDiffThreshold();
		}
		catch (NumberFormatException | ArithmeticException ex) {
			return false;
		}
	}

	/**
	 * 读取唯一的请求头值，缺失或重复时返回 null。
	 */
	private static String getSingleHeader(HttpServletRequest request, String name) {
		Enumeration<String> values = request.getHeaders(name);
		if (values == null || !values.hasMoreElements()) {
			return null;
		}
		String value = values.nextElement();
		return values.hasMoreElements() ? null : value;
	}

}
