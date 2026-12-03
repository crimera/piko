package okhttp3;

import java.io.Closeable;

public final class Response implements Closeable {
    public Request request() {
        throw new UnsupportedOperationException("Stub!");
    }

    public int code() {
        throw new UnsupportedOperationException("Stub!");
    }

    public boolean isSuccessful() {
        throw new UnsupportedOperationException("Stub!");
    }

    public ResponseBody body() {
        throw new UnsupportedOperationException("Stub!");
    }

    @Override
    public void close() {
        throw new UnsupportedOperationException("Stub!");
    }

    public Builder newBuilder() {
        throw new UnsupportedOperationException("Stub!");
    }

    public static class Builder {
        public Builder body(ResponseBody body) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Response build() {
            throw new UnsupportedOperationException("Stub!");
        }
    }
}
