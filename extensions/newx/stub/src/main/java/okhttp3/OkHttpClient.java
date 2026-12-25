package okhttp3;

import java.net.ProxySelector;
import java.util.List;

public class OkHttpClient {
    public static final class Builder {
        public List<Interceptor> interceptors() {
            throw new UnsupportedOperationException("Stub!");
        }

        public Builder addInterceptor(Interceptor interceptor) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Builder proxySelector(ProxySelector proxySelector) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Builder proxyAuthenticator(Authenticator proxyAuthenticator) {
            throw new UnsupportedOperationException("Stub!");
        }

        public Builder certificatePinner(CertificatePinner certificatePinner) {
            throw new UnsupportedOperationException("Stub!");
        }
    }
}
