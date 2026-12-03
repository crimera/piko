package okhttp3;

public abstract class RequestBody {
    public boolean isOneShot() {
        return false;
    }
}
