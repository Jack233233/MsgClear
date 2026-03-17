package com.example.wechataifilter.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.wechataifilter.R
import com.example.wechataifilter.databinding.ItemMessageBinding
import com.example.wechataifilter.model.ValueLevel
import com.example.wechataifilter.model.WeChatMessage
import com.google.android.material.chip.Chip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MessageHistoryAdapter(
    private val messages: List<WeChatMessage>,
    private val onCopyClick: (WeChatMessage, String) -> Unit,
    private val onDismissClick: (WeChatMessage) -> Unit
) : RecyclerView.Adapter<MessageHistoryAdapter.MessageViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val binding = ItemMessageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MessageViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        holder.bind(messages[position])
    }

    override fun getItemCount(): Int = messages.size

    inner class MessageViewHolder(
        private val binding: ItemMessageBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

        fun bind(message: WeChatMessage) {
            binding.apply {
                tvSender.text = message.sender
                tvTime.text = dateFormat.format(Date(message.timestamp))
                tvContent.text = message.content

                val analysis = message.analysis
                if (analysis != null) {
                    // 价值等级颜色和背景
                    val colorRes = when (analysis.valueLevel) {
                        ValueLevel.HIGH -> R.color.value_high
                        ValueLevel.MEDIUM -> R.color.value_medium
                        ValueLevel.LOW -> R.color.value_low
                    }

                    val lightColorRes = when (analysis.valueLevel) {
                        ValueLevel.HIGH -> R.color.value_high_light
                        ValueLevel.MEDIUM -> R.color.value_medium_light
                        ValueLevel.LOW -> R.color.value_low_light
                    }

                    // 设置卡片边框颜色
                    cardView.strokeColor = ContextCompat.getColor(itemView.context, colorRes)

                    // 设置紧急程度chip颜色
                    val color = ContextCompat.getColor(itemView.context, colorRes)
                    val lightColor = ContextCompat.getColor(itemView.context, lightColorRes)

                    tvUrgency.chipBackgroundColor = android.content.res.ColorStateList.valueOf(lightColor.and(0x40FFFFFF.toInt()))
                    tvUrgency.setTextColor(color)

                    // 总结
                    tvSummary.text = analysis.summary
                    tvSummary.visibility = View.VISIBLE

                    // 紧急程度标签
                    tvUrgency.visibility = View.VISIBLE
                    tvUrgency.text = when (analysis.urgency) {
                        com.example.wechataifilter.model.UrgencyLevel.URGENT -> "🔴 紧急"
                        com.example.wechataifilter.model.UrgencyLevel.NORMAL -> "🟡 普通"
                        com.example.wechataifilter.model.UrgencyLevel.LOW -> "🟢 可延后"
                    }

                    // 回复建议
                    chipGroupReplies.removeAllViews()
                    chipGroupReplies.visibility = View.VISIBLE

                    analysis.replySuggestions.take(3).forEach { suggestion ->
                        val chip = Chip(itemView.context).apply {
                            text = suggestion.content
                            isCheckable = false
                            setChipBackgroundColorResource(R.color.surfaceVariant)
                            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
                            chipStrokeWidth = 0f
                            setOnClickListener {
                                onCopyClick(message, suggestion.content)
                            }
                        }
                        chipGroupReplies.addView(chip)
                    }

                    // 忽略按钮
                    btnDismiss.setOnClickListener {
                        onDismissClick(message)
                    }

                } else {
                    tvSummary.visibility = View.GONE
                    tvUrgency.visibility = View.GONE
                    chipGroupReplies.visibility = View.GONE
                    cardView.strokeColor = ContextCompat.getColor(itemView.context, R.color.border)
                }
            }
        }
    }
}
