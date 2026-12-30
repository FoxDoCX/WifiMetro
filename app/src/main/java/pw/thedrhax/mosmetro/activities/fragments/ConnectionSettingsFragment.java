package pw.thedrhax.mosmetro.activities.fragments;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;

import pw.thedrhax.mosmetro.R;
import pw.thedrhax.mosmetro.activities.SafeViewActivity;
import pw.thedrhax.util.CaptivePortalFix;
import pw.thedrhax.util.Randomizer;

public class ConnectionSettingsFragment extends NestedFragment {
    private final Handler main = new Handler(Looper.getMainLooper());

    private void choices(String key, String[] labels, String... values) {
        androidx.preference.ListPreference list = findPreference(key);
        if (list == null) return;
        list.setEntries(labels);
        list.setEntryValues(values);
        list.setSummaryProvider(androidx.preference.ListPreference.SimpleSummaryProvider.getInstance());
    }

    @Override public void onResume() {
        super.onResume();
        refreshProfiles();
    }

    private void refreshProfiles() {
        Preference update = findPreference("wifi_profiles");
        if (update == null) return;
        int version = WifiProfiles.INSTANCE.getRevision();
        android.content.SharedPreferences prefs = getPreferenceManager().getSharedPreferences();
        StringBuilder info = new StringBuilder(version==0 ? "Встроенные профили" : "Пакет v"+version);
        for (String city : new String[]{"msk","spb","legacy"}) {
            String key = "wifi_web_"+city;
            if (prefs.contains(key)) info.append("\n").append(city.equals("msk") ? "Москва" :
                    city.equals("spb") ? "Петербург" : "Общий профиль")
                    .append(" · ").append(prefs.getBoolean(key,false) ? "WebView" : "V2");
        }
        String last = prefs.getString("profiles_auto_result","");
        if (!last.isEmpty()) info.append("\n").append(last);
        if (update.isEnabled()) update.setSummary(info);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.pref_conn, rootKey);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        new Randomizer(requireContext()).cached_useragent();
        setTitle(getString(R.string.pref_category_connection));

        choices("wifi_city", new String[]{"По адресу портала","Москва","Санкт-Петербург","Другой город · вручную"},
                "auto","msk","spb","manual");
        choices("wifi_operator", new String[]{"Определять автоматически","Только MT_FREE","Любая сеть · вручную"},
                "auto","mt","manual");
        choices("wifi_method", new String[]{"Авто · последний удачный способ","V2","WebView"},"auto","v2","web");
        findPreference("wifi_auto_profiles").setOnPreferenceChangeListener((item,value) -> {
            ProfileSync.schedule(requireContext(),Boolean.TRUE.equals(value));
            return true;
        });
        Preference update = findPreference("wifi_profiles");
        update.setOnPreferenceClickListener(p -> {
            android.content.Context app = requireContext().getApplicationContext();
            p.setEnabled(false);
            p.setSummary("Проверяем версию профилей…");
            new Thread(() -> {
                String message;
                try { message = WifiProfiles.INSTANCE.update(app); }
                catch (java.io.IOException ex) { message = "Источник недоступен"; }
                catch (Exception ex) { message = "Проверьте источник, подпись и версию пакета"; }
                String status = message;
                main.post(() -> {
                    p.setEnabled(true);
                    if (isAdded()) {
                        refreshProfiles();
                        p.setSummary(status + "\n" + p.getSummary());
                        android.widget.Toast.makeText(app,status,android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            }).start();
            return true;
        });
        findPreference("wifi_import").setOnPreferenceClickListener(p -> {
            startActivity(new Intent(requireContext(),TravelFiles.class).setAction("profiles"));
            return true;
        });
        findPreference("wifi_manual").setOnPreferenceClickListener(p -> {
            startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
            return true;
        });
        findPreference("wifi_report").setOnPreferenceClickListener(p -> {
            String report = pw.thedrhax.mosmetro.services.ConnectionTrace.report();
            new AlertDialog.Builder(requireContext()).setTitle("Диагностика Wi-Fi").setMessage(report)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton("Поделиться", (d,i) -> startActivity(Intent.createChooser(
                            new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report),null)))
                    .show();
            return true;
        });
        final CheckBoxPreference mmv2 = findPreference("pref_mosmetro_v2_wv");
        if (mmv2 != null) {
            Preference method = findPreference("wifi_method");
            method.setOnPreferenceChangeListener((p,value) -> {
                if (!"web".equals(value) || mmv2.isChecked()) return true;
                new AlertDialog.Builder(requireContext()).setMessage(R.string.pref_mosmetro_v2_wv_warning)
                    .setPositiveButton("Включить",(d,i) -> {
                        mmv2.setChecked(true);
                        ((androidx.preference.ListPreference)p).setValue("web");
                    }).setNegativeButton(android.R.string.cancel,null).show();
                return false;
            });
            mmv2.setOnPreferenceClickListener(preference -> {
                if (!mmv2.isChecked() && "web".equals(((androidx.preference.ListPreference)method).getValue()))
                    ((androidx.preference.ListPreference)method).setValue("auto");
                if (mmv2.isChecked()) {
                    mmv2.setChecked(false);
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.warning)
                            .setMessage(R.string.pref_mosmetro_v2_wv_warning)
                            .setPositiveButton("Включить", (d, i) -> mmv2.setChecked(true))
                            .setNegativeButton("Отмена", (d, i) -> d.cancel())
                            .setOnCancelListener(d -> mmv2.setChecked(false))
                            .setCancelable(true)
                            .show();
                    return false;
                }
                return true;
            });
        }

        CaptivePortalFix cpf = new CaptivePortalFix(requireContext());
        CheckBoxPreference pref_captive_fix = findPreference("pref_captive_fix");
        CheckBoxPreference pref_internet_midsession = findPreference("pref_internet_midsession");
        if (pref_captive_fix == null || pref_internet_midsession == null) return;

        boolean isApplied = cpf.isApplied();
        pref_captive_fix.setChecked(isApplied);
        if (isApplied) {
            pref_internet_midsession.setChecked(false);
            pref_internet_midsession.setEnabled(false);
        }
        if (cpf.hasSecureSettingsAccess()) {
            pref_captive_fix.setSummary(R.string.pref_captive_fix_summary);
        }

        pref_captive_fix.setOnPreferenceClickListener(preference -> {
            cpf.toggle(success -> main.post(() -> {
                boolean applied = cpf.isApplied();
                if (applied) pref_internet_midsession.setChecked(false);
                pref_internet_midsession.setEnabled(!applied);
                pref_captive_fix.setChecked(applied);
                if (!success) showCaptivePortalFixDialog();
            }));
            return true;
        });
    }

    private void showCaptivePortalFixDialog() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.root_unavailable)
                .setMessage(getString(R.string.captive_fix_message) + "\n\n"
                        + getString(R.string.captive_fix_adb))
                .setPositiveButton(R.string.captive_fix_open_manual, (dialog, which) ->
                        startActivity(new Intent(requireContext(), SafeViewActivity.class)
                                .putExtra("data", getString(R.string.captive_fix_manual_url))))
                .setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }
}
