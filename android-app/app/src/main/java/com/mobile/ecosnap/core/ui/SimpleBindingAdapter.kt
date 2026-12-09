package com.mobile.ecosnap.core.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding

/**
 * Adapter RecyclerView tổng quát dùng ViewBinding để tái sử dụng cho mọi danh sách mà không lặp lại boilerplate.
 */
class SimpleBindingAdapter<T, B : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup, Boolean) -> B,
    private val bind: (B, T, Int) -> Unit,
) : RecyclerView.Adapter<SimpleBindingAdapter.VH<B>>() {

    var items: List<T> = emptyList()
        private set

    class VH<B : ViewBinding>(val b: B) : RecyclerView.ViewHolder(b.root)

    @SuppressLint("NotifyDataSetChanged")
    fun submit(newItems: List<T>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH<B> =
        VH(inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH<B>, position: Int) =
        bind(holder.b, items[position], position)
}
