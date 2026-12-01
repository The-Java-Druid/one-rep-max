package com.javadruid.onerepmax.preferences;

import android.content.SharedPreferences;

public class SharedPreferencesOneRepMaxPreferences implements OneRepMaxPreferences {
    static final String KEY_SELECTED_ALGORITHM = "selected_algorithm";
    private final SharedPreferences prefs;

    public SharedPreferencesOneRepMaxPreferences(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    @Override
    public String getSavedAlgorithmName() {
        return prefs.getString(KEY_SELECTED_ALGORITHM, "");
    }
    @Override
    public void setSavedAlgorithmName(String name) {
        prefs.edit()
                .putString(KEY_SELECTED_ALGORITHM, name)
                .apply();
    }
}
