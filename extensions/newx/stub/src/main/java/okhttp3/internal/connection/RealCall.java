package okhttp3.internal.connection;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Response;

public final class RealCall implements Call {
    public OkHttpClient getClient() {
        throw new UnsupportedOperationException("Stub");
    }

    @Override
    public Response execute() {
        throw new UnsupportedOperationException("Stub");
    }
}
