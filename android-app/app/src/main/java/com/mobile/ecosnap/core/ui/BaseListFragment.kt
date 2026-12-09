package com.mobile.ecosnap.core.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.mobile.ecosnap.AppContainer
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.databinding.FragmentListFabBinding

/**
 * Khung tab danh sách dùng chung cho Partner & Admin (`fragment_list_fab.xml`):
 * tiêu đề + phụ đề + header tuỳ chọn + chip lọc + trạng thái (loading/empty/error) + SwipeRefresh + RecyclerView + FAB.
 *
 * Lớp con chỉ cần khai báo [title], [subtitle], cấu hình trong [onListReady] và tải dữ liệu trong [load].
 */
abstract class BaseListFragment : Fragment() {
    private var _b: FragmentListFabBinding? = null
    protected val b get() = _b!!
    protected val hasView get() = _b != null
    protected lateinit var state: StateViewHelper
    protected val container: AppContainer by lazy { requireContext().appContainer }

    abstract val title: String
    open val subtitle: String = ""

    /** Thiết lập adapter, chip lọc, FAB... (gọi một lần sau khi View được tạo). */
    protected abstract fun onListReady()

    /** Tải (lại) dữ liệu. */
    protected abstract fun load()

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentListFabBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.tvTitle.text = title
        b.tvSubtitle.text = subtitle
        b.tvSubtitle.visible(subtitle.isNotBlank())
        state = StateViewHelper(b.state, b.swipe)
        b.rv.layoutManager = LinearLayoutManager(requireContext())
        b.swipe.setColorSchemeResources(R.color.eco_primary)
        b.swipe.setOnRefreshListener { load() }
        onListReady()
        load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden && hasView) load()
    }

    /** Kết thúc refresh và hiển thị empty-state hoặc nội dung tuỳ danh sách. */
    protected fun <T> showList(
        adapter: SimpleBindingAdapter<T, *>,
        items: List<T>,
        emptyTitle: String,
        emptyMessage: String,
        emptyIcon: Int = R.drawable.ic_local_florist,
    ) {
        if (!hasView) return
        b.swipe.isRefreshing = false
        if (b.rv.adapter !== adapter) b.rv.adapter = adapter
        adapter.submit(items)
        if (items.isEmpty()) state.empty(emptyTitle, emptyMessage, emptyIcon) else state.hide()
    }

    protected fun showError(message: String) {
        if (!hasView) return
        b.swipe.isRefreshing = false
        state.error(message) { state.loading(); load() }
    }

    protected fun showLoadingIfEmpty(adapter: SimpleBindingAdapter<*, *>) {
        if (adapter.itemCount == 0 || b.rv.adapter !== adapter) state.loading()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
