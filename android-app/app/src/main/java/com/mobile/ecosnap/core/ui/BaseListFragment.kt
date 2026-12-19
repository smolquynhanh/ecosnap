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
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.databinding.FragmentListFabBinding

abstract class BaseListFragment : Fragment() {
    private var _b: FragmentListFabBinding? = null
    protected val b get() = _b!!
    protected val hasView get() = _b != null
    protected lateinit var state: StateViewHelper
    protected val container: AppContainer by lazy { requireContext().appContainer }

    abstract val title: String
    open val subtitle: String = ""

    protected abstract fun onListReady()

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
        b.swipe.setColorSchemeColors(requireContext().themeColor(R.attr.ecoPrimary))
        b.swipe.setOnRefreshListener { load() }
        onListReady()
        load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden && hasView) load()
    }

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
