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
 * 当前线程的验签主体上下文。
 * <p>
 * 过滤器在调用后续处理链前设置主体，处理结束后清理。主体不会自动传递到其他线程。
 *
 * @author Hccake
 * @since 2.0.0
 */
public final class SubjectHolder {

	private SubjectHolder() {
	}

	private static final ThreadLocal<Object> CONTEXT = new ThreadLocal<>();

	public static void setSubject(Object subject) {
		CONTEXT.set(subject);
	}

	public static Object getSubject() {
		return CONTEXT.get();
	}

	public static void clear() {
		CONTEXT.remove();
	}

}
