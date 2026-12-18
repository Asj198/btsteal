package ai.venice.btsteal

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import ai.venice.btsteal.model.DeviceEntry

class DevAdapter(
    private val context: Context,
    private val onA2dp: (DeviceEntry) -> Unit,
    private val onHfp: (DeviceEntry) -> Unit,
    private val onBle: (DeviceEntry) -> Unit,
    private val onLongPress: (DeviceEntry) -> Unit
) : RecyclerView.Adapter<DevAdapter.ViewHolder>() {
    private val items = mutableListOf<DeviceEntry>()

    fun submit(entries: List<DeviceEntry>) {
        items.clear()
        items.addAll(entries)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.row_dev, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val entry = items[position]
        holder.name.text = entry.name
        holder.mac.text = entry.mac
        holder.rssi.text = if (entry.currentlyVisible) "${entry.rssi} dBm" else lastSeenText(entry.lastSeen)
        holder.transport.text = entry.transport
        holder.bond.text = if (entry.bonded) "bonded" else "not bonded"
        holder.bars.progress = rssiBars(entry.rssi)
        holder.itemView.alpha = if (entry.currentlyVisible) 1f else 0.55f
        holder.a2dp.setOnClickListener { onA2dp(entry) }
        holder.hfp.setOnClickListener { onHfp(entry) }
        holder.ble.setOnClickListener { onBle(entry) }
        holder.itemView.setOnLongClickListener {
            onLongPress(entry)
            true
        }
    }

    private fun rssiBars(rssi: Int): Int = when {
        rssi >= -55 -> 4
        rssi >= -65 -> 3
        rssi >= -75 -> 2
        rssi >= -85 -> 1
        else -> 0
    }

    private fun lastSeenText(lastSeen: Long): String {
        val minutes = ((System.currentTimeMillis() - lastSeen).coerceAtLeast(0L) / 60_000L)
        return if (minutes < 1) "last seen now" else "last seen ${minutes}m ago"
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.deviceName)
        val mac: TextView = view.findViewById(R.id.deviceMac)
        val rssi: TextView = view.findViewById(R.id.deviceRssi)
        val transport: TextView = view.findViewById(R.id.transportBadge)
        val bond: TextView = view.findViewById(R.id.bondBadge)
        val bars: ProgressBar = view.findViewById(R.id.rssiBars)
        val a2dp: Button = view.findViewById(R.id.a2dpButton)
        val hfp: Button = view.findViewById(R.id.hfpButton)
        val ble: Button = view.findViewById(R.id.bleButton)
    }
}
