package pw.thedrhax.mosmetro.activities.fragments;

import android.os.Bundle;

import pw.thedrhax.mosmetro.R;

public class SettingsFragment extends NestedFragment {
    private int page;
    public int currentPage() { return page; }
    public void restorePage(int index) { page = index; }

    @Override
    public android.view.View onCreateView(android.view.LayoutInflater inflater,
            android.view.ViewGroup container, Bundle state) {
        android.view.View content = super.onCreateView(inflater, container, state);
        if (state != null) page = state.getInt("metroPage", page);
        return MetroUi.wrap(this, content, page, index -> page = index);
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        state.putInt("metroPage", page);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.preferences, rootKey);
    }
}
