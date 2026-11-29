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

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequestWrapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.StreamUtils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepeatBodyRequestWrapperTest {

	@Test
	void recordsReadFailureAndKeepsEmptyBodyFallback() throws IOException {
		HttpServletRequestWrapper request = failingRequest();

		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(request);

		assertTrue(wrapper.isBodyReadFailed());
		assertArrayEquals(new byte[0], wrapper.getBodyByteArray());
		assertEquals(-1, wrapper.getInputStream().read());
	}

	@Test
	void findsReadFailureThroughMultipleRequestWrappers() {
		RepeatBodyRequestWrapper failed = new RepeatBodyRequestWrapper(failingRequest());
		RepeatBodyRequestWrapper intermediate = new RepeatBodyRequestWrapper(new HttpServletRequestWrapper(failed));
		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(new HttpServletRequestWrapper(intermediate));

		assertTrue(wrapper.isBodyReadFailed());
	}

	@Test
	void keepsPartialReadFailureAsEmptyBody() {
		MockHttpServletRequest request = new MockHttpServletRequest() {
			@Override
			public ServletInputStream getInputStream() {
				return new ServletInputStream() {
					private boolean firstByte = true;

					@Override
					public int read() throws IOException {
						if (this.firstByte) {
							this.firstByte = false;
							return 'a';
						}
						throw new IOException("request body interrupted");
					}

					@Override
					public boolean isFinished() {
						return false;
					}

					@Override
					public boolean isReady() {
						return true;
					}

					@Override
					public void setReadListener(ReadListener listener) {
					}
				};
			}
		};

		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(request);

		assertTrue(wrapper.isBodyReadFailed());
		assertArrayEquals(new byte[0], wrapper.getBodyByteArray());
	}

	@Test
	void treatsNormallyEmptyBodyAsSuccessfulThroughNestedWrappers() throws IOException {
		RepeatBodyRequestWrapper inner = new RepeatBodyRequestWrapper(new MockHttpServletRequest());
		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(new HttpServletRequestWrapper(inner));

		assertFalse(wrapper.isBodyReadFailed());
		assertArrayEquals(new byte[0], wrapper.getBodyByteArray());
		assertEquals(-1, wrapper.getReader().read());
		assertTrue(wrapper.getInputStream().isFinished());
	}

	@ParameterizedTest
	@ValueSource(strings = { "UTF-8", "GBK", "UTF-16LE" })
	void readerUsesDeclaredEncodingAndCanReadAgain(String encoding) throws IOException {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setCharacterEncoding(encoding);
		request.setContent("中文正文".getBytes(Charset.forName(encoding)));
		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(request);

		assertEquals("中文正文", wrapper.getReader().readLine());
		assertEquals("中文正文", wrapper.getReader().readLine());
	}

	@Test
	void readerDefaultsToIso88591WithoutDeclaredEncoding() throws IOException {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setContent(new byte[] { (byte) 0xe9 });

		assertEquals("é", new RepeatBodyRequestWrapper(request).getReader().readLine());
	}

	@Test
	void inputStreamReportsReadinessAndEndOfBody() throws IOException {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setContent(new byte[] { 1, 2 });
		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(request);
		ServletInputStream stream = wrapper.getInputStream();

		assertTrue(stream.isReady());
		assertFalse(stream.isFinished());
		assertEquals(1, stream.read());
		assertFalse(stream.isFinished());
		assertEquals(2, stream.read());
		assertTrue(stream.isFinished());
		assertEquals(-1, stream.read());
		assertFalse(wrapper.getInputStream().isFinished());
	}

	@Test
	void rejectsUnsupportedNonBlockingReads() {
		ServletInputStream stream = new RepeatBodyRequestWrapper(new MockHttpServletRequest()).getInputStream();
		ReadListener listener = new ReadListener() {
			@Override
			public void onDataAvailable() {
			}

			@Override
			public void onAllDataRead() {
			}

			@Override
			public void onError(Throwable throwable) {
			}
		};

		assertThrows(UnsupportedOperationException.class, () -> stream.setReadListener(listener));
	}

	@Test
	void preservesRepeatedReadsAndOuterRequestBehavior() throws IOException {
		MockHttpServletRequest request = new MockHttpServletRequest();
		byte[] body = "cached body".getBytes(StandardCharsets.UTF_8);
		request.setContent(body);
		HttpServletRequestWrapper outer = new HttpServletRequestWrapper(request) {
			@Override
			public String getHeader(String name) {
				return "outer header";
			}
		};

		RepeatBodyRequestWrapper wrapper = new RepeatBodyRequestWrapper(outer);

		assertFalse(wrapper.isBodyReadFailed());
		assertArrayEquals(body, wrapper.getBodyByteArray());
		assertArrayEquals(body, StreamUtils.copyToByteArray(wrapper.getInputStream()));
		assertArrayEquals(body, StreamUtils.copyToByteArray(wrapper.getInputStream()));
		assertEquals("cached body", wrapper.getReader().readLine());
		assertSame(outer, wrapper.getRequest());
		assertEquals("outer header", wrapper.getHeader("X-Trace"));
	}

	private HttpServletRequestWrapper failingRequest() {
		return new HttpServletRequestWrapper(new MockHttpServletRequest()) {
			@Override
			public ServletInputStream getInputStream() throws IOException {
				throw new IOException("request body unavailable");
			}
		};
	}

}
