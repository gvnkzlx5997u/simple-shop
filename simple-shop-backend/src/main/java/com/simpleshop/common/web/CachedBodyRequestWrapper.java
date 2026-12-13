package com.simpleshop.common.web;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * 可重复读的请求体包装：字节先缓存，之后每次读取都从缓存开一段新流。
 *
 * <p>为什么需要它：{@code ContentCachingRequestWrapper} 的缓存方向是「下游读多少、记多少」。
 * 过滤器为了算指纹先读一遍，真实容器里的底层流已经耗尽，下游控制器只能读到空串。
 * MockMvc 的请求体在内存里可以反复读，所以这类问题单测发现不了，只会在联调时炸。
 *
 * <p>局限：表单参数由容器解析原始请求流，被包装后 {@code getParameter*} 取不到 body。
 * 幂等过滤器只作用于智能体 JSON 接口，不使用表单编码。
 */
public class CachedBodyRequestWrapper extends HttpServletRequestWrapper {

    private final byte[] body;

    public CachedBodyRequestWrapper(HttpServletRequest request, byte[] body) {
        super(request);
        this.body = body.clone();
    }

    @Override
    public ServletInputStream getInputStream() {
        return new CachedBodyInputStream(body);
    }

    @Override
    public BufferedReader getReader() throws IOException {
        String encoding = getCharacterEncoding();
        Charset charset = encoding == null || encoding.isBlank()
                ? StandardCharsets.UTF_8
                : Charset.forName(encoding);
        return new BufferedReader(new InputStreamReader(new ByteArrayInputStream(body), charset));
    }

    @Override
    public int getContentLength() {
        return body.length;
    }

    @Override
    public long getContentLengthLong() {
        return body.length;
    }

    /**
     * 每次调用都新建，保证过滤器读过的部分不影响下游；{@code ServletInputStream} 本身不可重置。
     */
    private static final class CachedBodyInputStream extends ServletInputStream {

        private final ByteArrayInputStream delegate;

        private CachedBodyInputStream(byte[] body) {
            this.delegate = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return delegate.read();
        }

        @Override
        public int read(byte[] bytes, int offset, int length) {
            return delegate.read(bytes, offset, length);
        }

        @Override
        public int available() {
            return delegate.available();
        }

        @Override
        public boolean isFinished() {
            return delegate.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            // 同步读取，不支持 Servlet 3.1 异步 IO；声明清楚胜过静默忽略监听器。
            throw new UnsupportedOperationException("Cached body stream does not support async IO");
        }
    }
}