package okhttp3;

import java.io.IOException;

public abstract class ResponseBody {
    public abstract MediaType contentType();

    public abstract long contentLength();

    public final byte[] bytes() throws IOException {
        throw new UnsupportedOperationException("Stub!");
    }

    public final String string() throws IOException {
        throw new UnsupportedOperationException("Stub!");
    }

    public static ResponseBody create(String content, MediaType contentType) {
        throw new UnsupportedOperationException("Stub!");
    }
}
