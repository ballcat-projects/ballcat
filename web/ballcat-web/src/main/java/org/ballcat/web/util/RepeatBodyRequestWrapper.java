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

package org.ballcat.web.util;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.ServletRequest;
import javax.servlet.ServletRequestWrapper;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;

import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StreamUtils;

/**
 * 支持重复读取请求体的 HTTP 请求包装器。
 * <p>
 * 请求体保存在内存中，提供同步读取，不支持通过 ReadListener 进行非阻塞读取。
 *
 * @author Hccake 2019/10/16 10:14
 */
@Slf4j
public class RepeatBodyRequestWrapper extends HttpServletRequestWrapper {

	private final byte[] bodyByteArray;

	private final Map<String, String[]> parameterMap;

	private boolean bodyReadFailed;

	public RepeatBodyRequestWrapper(HttpServletRequest request) {
		super(request);
		this.bodyByteArray = getByteBody(request);
		this.parameterMap = super.getParameterMap();
	}

	/**
	 * 按请求声明的字符编码读取正文，未声明时使用 ISO-8859-1。
	 * @return 从正文开头读取的 Reader，不为 null
	 * @throws IllegalArgumentException 请求声明的字符编码无效
	 */
	@Override
	public BufferedReader getReader() {
		String encoding = getCharacterEncoding();
		Charset charset = encoding == null ? StandardCharsets.ISO_8859_1 : Charset.forName(encoding);
		return new BufferedReader(new InputStreamReader(getInputStream(), charset));
	}

	@Override
	public ServletInputStream getInputStream() {
		final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(this.bodyByteArray);
		return new ServletInputStream() {
			@Override
			public boolean isFinished() {
				return byteArrayInputStream.available() == 0;
			}

			@Override
			public boolean isReady() {
				return true;
			}

			@Override
			public void setReadListener(ReadListener readListener) {
				throw new UnsupportedOperationException("请求体包装器不支持非阻塞读取");
			}

			@Override
			public int read() {
				return byteArrayInputStream.read();
			}
		};
	}

	/**
	 * 获取已读取的请求体字节。
	 * @return 内部字节数组；读取是否失败通过 {@link #isBodyReadFailed()} 判断
	 */
	public byte[] getBodyByteArray() {
		return this.bodyByteArray;
	}

	/**
	 * 检查本包装器及内层 RepeatBodyRequestWrapper 是否记录了请求体读取失败。
	 * @return 发生读取异常时返回 true，正常空请求体返回 false
	 */
	public boolean isBodyReadFailed() {
		ServletRequest request = this;
		while (request instanceof ServletRequestWrapper) {
			if (request instanceof RepeatBodyRequestWrapper && ((RepeatBodyRequestWrapper) request).bodyReadFailed) {
				return true;
			}
			request = ((ServletRequestWrapper) request).getRequest();
		}
		return false;
	}

	private byte[] getByteBody(HttpServletRequest request) {
		byte[] body = new byte[0];
		try {
			body = StreamUtils.copyToByteArray(request.getInputStream());
		}
		catch (IOException e) {
			this.bodyReadFailed = true;
			log.error("解析流中数据异常", e);
		}
		return body;
	}

	/**
	 * 返回创建包装器时从原请求取得的参数。
	 * @return 原请求提供的参数映射
	 */
	@Override
	public Map<String, String[]> getParameterMap() {
		return this.parameterMap;
	}

}
