package tw.fatminmin.xposed.minminguard.next.ui.fragments;

import android.os.Bundle;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import tw.fatminmin.xposed.minminguard.next.Common;
import tw.fatminmin.xposed.minminguard.next.FrameworkInfo;
import tw.fatminmin.xposed.minminguard.next.RootAccessChecker;
import tw.fatminmin.xposed.minminguard.next.R;
import tw.fatminmin.xposed.minminguard.next.ui.MainActivity;
import tw.fatminmin.xposed.minminguard.next.ui.adapter.AppsAdapter;
import tw.fatminmin.xposed.minminguard.next.ui.models.AppDetails;

import java.util.ArrayList;

public class MainFragment extends Fragment
{
    public boolean isAlive = false;
    private MainActivity mainActivity;
    private FragmentMode mMode;
    private Button mBtnMode;
    private AppsAdapter adapter;
    private View mBatchBar;
    private TextView mTxtBatchCount;
    private Button mBtnBatchSelectAll;
    private TextView mTxtRuntime;
    private TextView mTxtXposedEnabled;
    private Button mBtnCheckRoot;
    private RootAccessChecker.Status rootStatus = RootAccessChecker.Status.NOT_CHECKED;

    private final View.OnClickListener btnModeClick = new View.OnClickListener()
    {
        @Override
        public void onClick(View v)
        {
            mainActivity.applyPendingChanges(mMode);
        }
    };

    public static MainFragment newInstance(FragmentMode mode)
    {
        MainFragment fragment = new MainFragment();
        Bundle args = new Bundle();
        args.putInt("mode", mode.ordinal());
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState)
    {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        mMode = FragmentMode.values()[getArguments().getInt("mode")];
    }

    public void refreshUI()
    {
        if (mBtnMode != null)
        {
            mBtnMode.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item)
    {
        return super.onOptionsItemSelected(item);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState)
    {
        mainActivity = (MainActivity) getActivity();
        View view = inflater.inflate(R.layout.fragment_main, container, false);

        mTxtXposedEnabled = view.findViewById(R.id.txt_xposed_enable);
        mTxtRuntime = view.findViewById(R.id.txt_runtime);
        mBtnCheckRoot = view.findViewById(R.id.btn_check_root);
        rootStatus = mainActivity.getRootAccessStatus();
        TextView mTxtModeInfo = view.findViewById(R.id.txt_mode_info);
        mBtnMode = view.findViewById(R.id.btn_mode);

        int modeInfoRes;
        switch (mMode)
        {
            case AUTO:
                modeInfoRes = R.string.mode_info_auto;
                break;
            case WHITELIST:
                modeInfoRes = R.string.mode_info_whitelist;
                break;
            case BLACKLIST:
            default:
                modeInfoRes = R.string.mode_info_blacklist;
                break;
        }
        mTxtModeInfo.setText(modeInfoRes);

        refreshFrameworkStatus();
        updateRootAccessButton();

        mBtnCheckRoot.setOnClickListener(v -> mainActivity.checkRootAccess());
        mBtnMode.setOnClickListener(btnModeClick);

        RecyclerView mRecyclerView = view.findViewById(R.id.recycler_view);
        mRecyclerView.setLayoutManager(new LinearLayoutManager(mainActivity));
        adapter = new AppsAdapter(getActivity(), mainActivity.masterAppList, mMode);
        mRecyclerView.setAdapter(adapter);

        mBatchBar = view.findViewById(R.id.batch_bar);
        mTxtBatchCount = view.findViewById(R.id.txt_batch_count);
        mBtnBatchSelectAll = view.findViewById(R.id.btn_batch_select_all);
        mBtnBatchSelectAll.setOnClickListener(v -> adapter.toggleSelectAll());
        view.findViewById(R.id.btn_batch_enable).setOnClickListener(v -> applyBatch(true));
        view.findViewById(R.id.btn_batch_disable).setOnClickListener(v -> applyBatch(false));
        view.findViewById(R.id.btn_batch_cancel).setOnClickListener(v -> exitSelectionMode());
        adapter.setOnSelectionChangedListener(count ->
        {
            if (mTxtBatchCount != null)
            {
                mTxtBatchCount.setText(getString(R.string.batch_selected, count));
            }
            updateSelectAllLabel(count);
        });
        adapter.setOnSelectionModeListener(this::enterSelectionMode);

        if (mMode == FragmentMode.AUTO)
        {
            mBatchBar.setVisibility(View.GONE);
        }
        else
        {
            mTxtBatchCount.setText(getString(R.string.batch_selected, 0));
            updateSelectAllLabel(0);
        }

        isAlive = true;
        return view;
    }

    public void setRootAccessStatus(RootAccessChecker.Status status)
    {
        rootStatus = status == null ? RootAccessChecker.Status.FAILED : status;
        updateRootAccessButton();
    }

    private void updateRootAccessButton()
    {
        if (mBtnCheckRoot != null)
        {
            boolean showButton = rootStatus != RootAccessChecker.Status.AVAILABLE
                    && rootStatus != RootAccessChecker.Status.CHECKING
                    && rootStatus != RootAccessChecker.Status.NOT_CHECKED;
            mBtnCheckRoot.setVisibility(showButton ? View.VISIBLE : View.GONE);
            mBtnCheckRoot.setEnabled(showButton);
            mBtnCheckRoot.setText(R.string.root_check_access);
        }
        updateRuntimeStatus();
    }

    private void updateRuntimeStatus()
    {
        if (mTxtRuntime != null && getContext() != null)
        {
            mTxtRuntime.setText(FrameworkInfo.describe(getContext(), rootStatus));
        }
    }

    private void refreshFrameworkStatus()
    {
        if (getContext() == null)
        {
            return;
        }

        boolean active = FrameworkInfo.isFrameworkActive(getContext());
        if (mTxtXposedEnabled != null)
        {
            mTxtXposedEnabled.setVisibility(active ? View.GONE : View.VISIBLE);
        }
        updateRuntimeStatus();
    }

    @Override
    public void onResume()
    {
        super.onResume();
        refreshFrameworkStatus();
    }

    private void applyBatch(boolean enable)
    {
        java.util.List<String> selected = adapter.getSelectedPackages();
        if (selected.isEmpty())
        {
            exitSelectionMode();
            return;
        }
        adapter.stagePackagesEnabled(selected, enable);
        exitSelectionMode();
    }

    private void exitSelectionMode()
    {
        if (adapter != null)
        {
            adapter.setSelectionMode(false);
        }
        if (mTxtBatchCount != null)
        {
            mTxtBatchCount.setText(getString(R.string.batch_selected, 0));
        }
        updateSelectAllLabel(0);
    }

    private void enterSelectionMode()
    {
        if (mMode == FragmentMode.AUTO || adapter == null || mBatchBar == null)
        {
            return;
        }
        adapter.setSelectionMode(true);
        mBatchBar.setVisibility(View.VISIBLE);
        mTxtBatchCount.setText(getString(R.string.batch_selected, 0));
        updateSelectAllLabel(0);
    }

    private void updateSelectAllLabel(int count)
    {
        if (mBtnBatchSelectAll == null || adapter == null)
        {
            return;
        }
        boolean allSelected = count > 0 && count >= adapter.getItemCount();
        mBtnBatchSelectAll.setText(allSelected ? R.string.batch_deselect_all : R.string.batch_select_all);
    }

    public void onAdapterSelectionRequested()
    {
        enterSelectionMode();
    }

    public FragmentMode getMode()
    {
        return mMode;
    }

    public void updateAndNotify(ArrayList<AppDetails> list)
    {
        if (adapter != null)
        {
            adapter.setAppList(list);
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onDestroyView()
    {
        super.onDestroyView();
        isAlive = false;
        adapter = null;
        mTxtRuntime = null;
        mTxtXposedEnabled = null;
        mBtnCheckRoot = null;
    }

    public enum FragmentMode
    {
        AUTO, BLACKLIST, WHITELIST
    }
}
