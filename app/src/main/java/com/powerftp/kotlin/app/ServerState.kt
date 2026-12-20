package com.powerftp.kotlin.app

import com.powerftp.kotlin.core.NetworkAddresses
import com.powerftp.kotlin.core.ServeTransfer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ServeConfig(
    val rootPath: String,
    val username: String,
    val password: String,
    val port: Int,
    val useTls: Boolean
)

data class ServeStatus(
    val phase: String = "stopped",
    val useTls: Boolean = true,
    val port: Int = 2121,
    val rootPath: String = "",
    val username: String = "",
    val addresses: List<String> = emptyList(),
    val clients: Int = 0,
    val transfers: List<ServeTransfer> = emptyList(),
    val lastReceivedName: String = "",
    val lastReceivedTime: Long = 0,
    val error: String = "",
    val activeConfig: ServeConfig? = null
) {
    val isRunning: Boolean get() = phase == "running"
    val isStarting: Boolean get() = phase == "starting"
    val active: Boolean get() = phase == "running" || phase == "starting"
}

/** Process-wide Serve status shared by the foreground service and the UI. */
object ServerState {
    private val _status = MutableStateFlow(ServeStatus())
    val status: StateFlow<ServeStatus> = _status

    @Synchronized
    fun starting(config: ServeConfig) {
        _status.value = ServeStatus(
            phase = "starting",
            useTls = config.useTls,
            port = config.port,
            rootPath = config.rootPath,
            username = config.username,
            addresses = NetworkAddresses.localIPv4Addresses(),
            activeConfig = config
        )
    }

    @Synchronized
    fun running(config: ServeConfig, addresses: List<String>) {
        _status.value = _status.value.copy(
            phase = "running",
            useTls = config.useTls,
            port = config.port,
            rootPath = config.rootPath,
            username = config.username,
            addresses = addresses.ifEmpty { listOf("127.0.0.1") },
            clients = 0,
            transfers = emptyList(),
            error = "",
            activeConfig = config
        )
    }

    @Synchronized
    fun stopped() {
        _status.value = ServeStatus()
    }

    @Synchronized
    fun failed(message: String) {
        _status.value = _status.value.copy(
            phase = "error",
            error = message,
            addresses = emptyList(),
            clients = 0,
            transfers = emptyList(),
            activeConfig = null
        )
    }

    @Synchronized
    fun clientsChanged(count: Int) {
        _status.value = _status.value.copy(clients = count.coerceAtLeast(0))
    }

    @Synchronized
    fun transfersChanged(transfers: List<ServeTransfer>) {
        _status.value = _status.value.copy(transfers = transfers)
    }

    @Synchronized
    fun fileReceived(name: String) {
        _status.value = _status.value.copy(
            lastReceivedName = name,
            lastReceivedTime = System.currentTimeMillis()
        )
    }
}
