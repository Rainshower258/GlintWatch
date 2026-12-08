package com.glintwatch.core

/** 两个入口分别持有扫描请求，同一通道只启动一次，最后一个请求释放时才停止。 */
class ModuleControl(
    private val allIds: Set<String>,
    private val transientIds: Set<String> = setOf(Modules.LAN),
) {
    data class Requests(
        val modules: Set<String> = emptySet(),
        val finder: Set<String> = emptySet(),
    ) {
        val enabled: Set<String> get() = modules + finder
    }

    data class Action(
        val toStart: Set<String> = emptySet(),
        val toStop: Set<String> = emptySet(),
        val requests: Requests,
    )

    private var requests = Requests()
    private var running = emptySet<String>()
    private var foreground = false

    fun enabledSnapshot(): Set<String> = requests.enabled
    fun runningSnapshot(): Set<String> = running

    private fun transition(desired: Set<String>): Action {
        val action = Action(desired - running, running - desired, requests)
        running = desired
        return action
    }

    fun onForeground(): Action {
        foreground = true
        return transition(running + (requests.enabled - transientIds))
    }

    fun onBackground(): Action {
        foreground = false
        requests = requests.copy(modules = requests.modules - transientIds)
        return transition(emptySet())
    }

    fun enable(id: String): Action = enableBatch(setOf(id))

    fun enableBatch(ids: Collection<String>): Action {
        val valid = ids.intersect(allIds)
        requests = requests.copy(modules = requests.modules + valid)
        return transition(if (foreground) running + valid else running)
    }

    fun disable(id: String): Action {
        requests = requests.copy(modules = requests.modules - id)
        return transition(running.intersect(requests.enabled))
    }

    fun toggle(id: String): Action = if (id in requests.modules) disable(id) else enable(id)

    fun setFinderChannel(id: String, enabled: Boolean): Action {
        require(id in allIds && (id == Modules.BLE || id == Modules.WIFI))
        requests = requests.copy(finder = if (enabled) requests.finder + id else requests.finder - id)
        val desired = if (enabled && foreground) running + id else running.intersect(requests.enabled)
        return transition(desired)
    }

    fun stopFinder(): Action {
        requests = requests.copy(finder = emptySet())
        return transition(running.intersect(requests.modules))
    }

    fun onSelfStopped(id: String): Action {
        running = running - id
        requests = Requests(requests.modules - id, requests.finder - id)
        return Action(requests = requests)
    }

    fun disableAll(): Action {
        requests = Requests()
        return transition(emptySet())
    }

    fun onPermissionsChanged(): Action {
        val restart = if (foreground) requests.enabled - transientIds else emptySet()
        running = running + restart
        return Action(toStart = restart, toStop = restart, requests = requests)
    }
}
