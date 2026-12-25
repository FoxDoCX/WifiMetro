/**
 * Wi-Fi в метро (pw.thedrhax.mosmetro, Moscow Wi-Fi autologin)
 * Copyright © 2015 Dmitry Karikh <the.dr.hax@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package pw.thedrhax.mosmetro.activities;

import androidx.appcompat.app.AppCompatActivity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import androidx.preference.PreferenceManager;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import pw.thedrhax.util.SystemBarUtils;
import pw.thedrhax.util.ThemeUtils;

import android.text.method.LinkMovementMethod;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import java.util.LinkedList;

import pw.thedrhax.mosmetro.R;
import pw.thedrhax.mosmetro.services.ConnectionPhase;
import pw.thedrhax.mosmetro.services.ConnectionService;
import pw.thedrhax.util.Logger;
import pw.thedrhax.util.Util;

public class DebugActivity extends AppCompatActivity {
    public static final String INTENT_VIEW_ONLY = "view_only";

    // UI Elements
    private RecyclerView text_messages;
    private LogAdapter text_messages_adapter;
    private Button button_connect;

    // Status variables
    private long openedAt;
    private ConnectionPhase displayed = ConnectionPhase.IDLE;

    // Receivers
    private BroadcastReceiver service_state;
    private IntentFilter service_filter;

    // Callbacks
    private Logger.Callback logger_callback;

    /** Called when the activity is first created. */
    @Override
    public void onCreate(Bundle savedInstanceState) {
		ThemeUtils.apply(this);
		SystemBarUtils.prepare(this);
		super.onCreate(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                returnToSettings();
            }
        });
		openedAt = savedInstanceState == null ? android.os.SystemClock.elapsedRealtimeNanos()
                : savedInstanceState.getLong("openedAt");
		setContentView(R.layout.debug_activity);
		SystemBarUtils.apply(this);
        if (ThemeUtils.isDark(this)) {
            View root = findViewById(android.R.id.content);
            if (root instanceof ViewGroup && ((ViewGroup) root).getChildCount() > 0) {
                View page = ((ViewGroup) root).getChildAt(0);
                page.setBackgroundColor(ContextCompat.getColor(this, R.color.bgSecondaryDarkTheme));
            }
            View log = findViewById(R.id.text_messages);
            if (log != null) {
                log.setBackgroundColor(ContextCompat.getColor(this, R.color.bgSurfaceDarkTheme));
            }
        }

        button_connect = (Button) findViewById(R.id.button_connect);
        service_state = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                renderPhase();
            }
        };
        service_filter = new IntentFilter(ConnectionService.ACTION_EVENT);
        service_filter.addAction(ConnectionService.ACTION_EVENT_CONNECTED);
        service_filter.addAction(ConnectionService.ACTION_EVENT_DISCONNECTED);

        text_messages = (RecyclerView)findViewById(R.id.text_messages);
        text_messages_adapter = new LogAdapter();
        text_messages.setAdapter(text_messages_adapter);
        text_messages.setLayoutManager(new LinearLayoutManager(this));
        text_messages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                super.onScrollStateChanged(recyclerView, newState);
                text_messages_adapter.autoscroll = !recyclerView.canScrollVertically(1);
            }
        });

        logger_callback = new Logger.Callback() {
            @Override
            public void log(Logger.LEVEL level, CharSequence message) {
                if (level != text_messages_adapter.getLevel()) return;
                text_messages_adapter.refresh();
            }
        };

        Intent intent = getIntent();

        boolean view_only = false;
        if (intent != null) {
            view_only = intent.getBooleanExtra(INTENT_VIEW_ONLY, false);
        }

        if (savedInstanceState == null && !ConnectionService.isRunning() && !view_only){
            button_connect(null);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putLong("openedAt", openedAt);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(service_state);
        Logger.unregisterCallback(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.registerReceiver(this, service_state, service_filter, false);
        Logger.registerCallback(this, logger_callback);
        text_messages_adapter.refresh();

        renderPhase();
    }

    private void renderPhase() {
        displayed = ConnectionService.phase(openedAt);
        button_connect.setText(displayed.connected() ? R.string.done :
                displayed == ConnectionPhase.CONNECTING ? R.string.stop : R.string.retry);
        TextView heading = findViewById(R.id.connection_heading);
        heading.setText(displayed.connected() ? R.string.metro_online : R.string.log);
        invalidateOptionsMenu();
    }

    @Override public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.id.action_stop_monitor).setVisible(displayed == ConnectionPhase.MONITORING);
        return super.onPrepareOptionsMenu(menu);
    }

    // ActionBar Menu
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.debug_activity, menu);
        ThemeUtils.addToggleToMenu(this, menu);

        // Show back button in menu
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (ThemeUtils.handleMenuItem(this, item)) {
            return true;
        }
        if (item.getItemId() == R.id.action_stop_monitor) {
            if (ConnectionService.phase(openedAt) == ConnectionPhase.MONITORING) stopServiceFromScreen();
            return true;
        }
        switch (item.getItemId()) {
            case R.id.action_report:
                startActivity(new Intent(this, FeedbackActivity.class));
                return true;

            case R.id.action_share:
                SharedPreferences settings = PreferenceManager.getDefaultSharedPreferences(this);

                if (!settings.getBoolean("pref_share_warning", false)) {
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.pref_share_warning)
                            .setMessage(R.string.pref_share_warning_summary)
                            .setPositiveButton(R.string.ok, (dialog, which) -> Logger.share(DebugActivity.this))
                            .setNegativeButton(R.string.cancel, null)
                            .setNeutralButton(R.string.do_not_warn, (dialog, which) -> {
                                PreferenceManager.getDefaultSharedPreferences(DebugActivity.this)
                                        .edit().putBoolean("pref_share_warning", true).apply();
                                Logger.share(DebugActivity.this);
                            })
                            .show();
                } else {
                    Logger.share(this);
                }

                return true;

            case android.R.id.home:
                returnToSettings();
                return true;

            case R.id.action_clear:
                new AlertDialog.Builder(this)
                        .setTitle(R.string.log_wipe_confirmation)
                        .setPositiveButton(R.string.ok, (dialog, which) -> {
                            Logger.wipe();
                            text_messages_adapter.refresh();
                        })
                        .setNeutralButton(R.string.cancel, (dialog, which) -> {})
                        .show();
                return true;

            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void returnToSettings() {
        startActivity(
                new Intent(this, SettingsActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        );
        finish();
    }

    public void button_connect (final View view) {
        if (view != null && displayed != ConnectionService.phase(openedAt)) {
            renderPhase();
            return;
        }
        if (displayed.connected()) {
            returnToSettings();
        } else if (displayed == ConnectionPhase.CONNECTING) {
            stopServiceFromScreen();
        } else {
            Util.startService(this, new Intent(this, ConnectionService.class)
                    .putExtra(ConnectionService.EXTRA_DEBUG, true));
        }
    }

    private void stopServiceFromScreen() {
        Util.startService(this, new Intent(this, ConnectionService.class)
                .setAction(ConnectionService.ACTION_STOP));
    }

    // Handle debug log checkbox
    public void show_debug_log (View view) {
        text_messages_adapter.showDebug(((CheckBox)view).isChecked());
    }

    public class LogAdapter extends RecyclerView.Adapter<LogAdapter.ViewHolder> {
        private boolean show_debug = false;
        private boolean autoscroll = true;

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView mTextView;

            ViewHolder(TextView view) {
                super(view);
                mTextView = view;
            }
        }

        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            TextView view = new TextView(parent.getContext());
            view.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            view.setTextColor(ThemeUtils.isDark(parent.getContext())
                    ? ContextCompat.getColor(parent.getContext(), R.color.textPrimaryDarkTheme)
                    : ContextCompat.getColor(parent.getContext(), R.color.textPrimary));
            view.setLineSpacing(0, 1.18f);
            view.setMovementMethod(LinkMovementMethod.getInstance());
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(ViewHolder holder, int position) {
            holder.mTextView.setTypeface(show_debug ? Typeface.MONOSPACE : Typeface.DEFAULT);
            holder.mTextView.setTextSize(show_debug ? 13 : 15);
            holder.mTextView.setText(getDataset().get(position));
        }

        @Override
        public int getItemCount() {
            return getDataset().size();
        }

        private Logger.LEVEL getLevel() {
            return show_debug ? Logger.LEVEL.DEBUG : Logger.LEVEL.INFO;
        }

        private LinkedList<CharSequence> getDataset() {
            return Logger.read(getLevel());
        }

        void showDebug(boolean enabled) {
            show_debug = enabled;
            refresh();
        }

        void refresh() {
            notifyDataSetChanged();

            if (autoscroll) {
                text_messages.scrollToPosition(text_messages_adapter.getItemCount() - 1);
            }
        }
    }
}
