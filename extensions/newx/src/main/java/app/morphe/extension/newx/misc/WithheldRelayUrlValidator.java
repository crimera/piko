package app.morphe.extension.newx.misc;

import androidx.annotation.Nullable;

import app.morphe.extension.crimera.settings.SettingsValueValidator;
import app.morphe.extension.shared.StringRef;

public final class WithheldRelayUrlValidator implements SettingsValueValidator {
    @Override
    @Nullable
    public String errorMessage(String value) {
        if (WithheldBypass.isValidHttpUrl(value)) return null;
        return StringRef.str("piko_newx_withheld_url_invalid");
    }
}
