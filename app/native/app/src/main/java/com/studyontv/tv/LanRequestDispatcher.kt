package com.studyontv.tv

import java.io.Closeable
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 限制已接收连接数；拒绝和停机时也关闭 Socket，避免队列耗尽 TV 内存与文件描述符。 */
internal class LanRequestDispatcher(workers: Int, queueCapacity: Int = 16, private val handle: (Socket) -> Unit) : Closeable {
    private val clients = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
    private val pool = ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(queueCapacity), { r ->
        Thread(r, "sotv-http").apply { isDaemon = true }
    }, ThreadPoolExecutor.AbortPolicy())

    fun dispatch(client: Socket): Boolean {
        clients.add(client)
        return try {
            pool.execute {
                try { handle(client) } finally { closeClient(client) }
            }
            true
        } catch (_: RejectedExecutionException) {
            closeClient(client)
            false
        }
    }

    private fun closeClient(client: Socket) {
        try { client.close() } catch (_: Exception) { }
        finally { clients.remove(client) }
    }

    override fun close() {
        pool.shutdownNow()
        clients.toList().forEach(::closeClient)
    }
}
