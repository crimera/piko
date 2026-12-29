package okhttp3;

public final class Request {
    public HttpUrl url() {
        throw new UnsupportedOperationException("Stub!");
    }

    public String method() {
        throw new UnsupportedOperationException("Stub!");
    }

    public RequestBody body() {
        throw new UnsupportedOperationException("Stub!");
    }

    public String header(String name) {
        throw new UnsupportedOperationException("Stub!");
    }

    public Builder newBuilder() {
        throw new UnsupportedOperationException("Stub!");
    }

    public static class Builder {
        public Builder url(HttpUrl url) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Builder header(String name, String value) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Builder removeHeader(String name) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Request build() {
            throw new UnsupportedOperationException("Stub!");
        }
    }
}
