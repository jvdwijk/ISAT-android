// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Where a session is. The app turns these into its own text. */
sealed interface SteamStep {
    data object Connecting : SteamStep
    /** Show [url] as a QR code. Comes again when Steam changes the code; any other step means: hide it. */
    class Scan(val url: String) : SteamStep
    /** The player approved the code, and the login is saved. */
    data object Approved : SteamStep
    data object SigningIn : SteamStep
    /** This server was busy. */
    data object TryingAnotherServer : SteamStep
    /** Signed in, the work has started. */
    data object Working : SteamStep
}

enum class SteamProblem {
    /** This [SteamSession] is already running. */
    ALREADY_RUNNING,
    /** No saved login, or an unreadable one, and scanning wasn't allowed. */
    NO_LOGIN,
    /** Steam can't be reached. */
    OFFLINE,
    /** No answer, or the code wasn't scanned in time. */
    TIMED_OUT,
    SCAN_FAILED,
    /** Every server tried was busy. */
    BUSY,
    /** The saved login is no longer valid and has been forgotten. */
    SIGNED_OUT,
    /** Steam said no for another reason, see [SteamException.result]. */
    REFUSED,
    CANCELLED,
}

class SteamException(val problem: SteamProblem, val result: EResult? = null, cause: Throwable? = null) :
    Exception("Steam: $problem" + (result?.let { " ($it)" } ?: ""), cause)

/** Hand one to [SteamSession.run] to be able to stop it. Works before the session starts too. */
class SteamCancel {
    @Volatile var cancelled = false
        private set
    fun cancel() { cancelled = true }
}

/** What the work of a session gets. */
class SteamScope internal constructor(val client: SteamClient, private val cancel: SteamCancel, private val online: () -> Boolean) {
    /** The player stopped it. */
    val cancelled get() = cancel.cancelled
    /** False once Steam dropped the connection. */
    val connected get() = online()
    /** False when the work should end: cancelled, or the connection is gone. */
    val active get() = connected && !cancel.cancelled
}

/** What to do with Steam's answer to a sign-in. */
internal enum class LogonAnswer {
    OK, RETRY, BUSY, LOGIN_BAD, REFUSED;

    companion object {
        /** One server is busy while Steam itself is up: another server may say yes. */
        private val TRY_LATER = setOf(EResult.ServiceUnavailable, EResult.TryAnotherCM, EResult.Busy, EResult.Timeout)
        private val BAD = setOf(EResult.InvalidPassword, EResult.AccessDenied, EResult.Expired, EResult.Revoked, EResult.InvalidSignature)
        const val MAX_RETRIES = 3

        fun of(result: EResult, retries: Int) = when (result) {
            EResult.OK -> OK
            in TRY_LATER -> if (retries < MAX_RETRIES) RETRY else BUSY
            in BAD -> LOGIN_BAD
            else -> REFUSED
        }
    }
}

/**
 * Signs in to Steam, does some work and signs off. Downloads, cloud saves, achievements and [SteamPresence] all go
 * through here. The player approves a QR code in the Steam phone app once; the app never sees a password.
 *
 * [loginId] must differ between kinds of sessions that can overlap: Steam ends a session when another one signs in
 * with the same id. [deviceName] is what the player sees in Steam's list of devices.
 */
class SteamSession internal constructor(/** Null: [anonymous]. */ private val store: LoginStore?, private val times: Times, private val newLink: () -> SteamLink) {
    constructor(store: LoginStore, loginId: Int, deviceName: String) : this(store, Times(), { JavaSteamLink(loginId, deviceName) })

    enum class Scan { NEVER, WHEN_NEEDED,
        /** Also when there is a login: to change accounts. The old login stays until the new one is approved. */
        ALWAYS }

    internal class Times(
        val signIn: Long = 60_000, val scan: Long = 300_000, val retry: Long = 1_500,
        /** How long cancelled work may take to end before the connection is cut. */
        val grace: Long = 5_000,
        val goodbye: Long = 2_000, val scanError: Long = 1_000, val pump: Long = 200,
    )

    private val busy = AtomicBoolean()
    val running get() = busy.get()

    /**
     * Runs [work] while signed in and returns its result. Blocks: call it off the main thread. Throws a
     * [SteamException], or whatever [work] threw. It always waits for [work] to end, also when Steam drops the
     * connection, so two sessions never work at the same time.
     *
     * [onStep] runs on the calling thread. [setup] runs before connecting, for handlers and callbacks that must not
     * miss what Steam sends right after the sign-in; those run on the calling thread and must not block.
     */
    fun <T> run(
        scan: Scan = Scan.NEVER,
        cancel: SteamCancel = SteamCancel(),
        onStep: (SteamStep) -> Unit = {},
        setup: (SteamClient, CallbackManager) -> Unit = { _, _ -> },
        work: (SteamScope) -> T,
    ): T {
        if (!busy.compareAndSet(false, true)) throw SteamException(SteamProblem.ALREADY_RUNNING)
        try { return Attempt(scan, cancel, onStep, work).run(setup) } finally { busy.set(false) }
    }

    /** One call of [run]. Everything here happens on the calling thread; other threads hand their news over with [post]. */
    private inner class Attempt<T>(scan: Scan, private val cancel: SteamCancel, private val onStep: (SteamStep) -> Unit, private val work: (SteamScope) -> T) :
        SteamLink.Events {
        private var login = if (store == null) ANONYMOUS else if (scan == Scan.ALWAYS) null else store.read()
        private val scanning = login == null

        init { if (scanning && scan == Scan.NEVER) throw SteamException(SteamProblem.NO_LOGIN) }

        private val link = newLink()
        private val posted = ConcurrentLinkedQueue<() -> Unit>()
        private fun post(f: () -> Unit) { posted.add(f) }

        @Volatile private var connected = false
        private var everConnected = false
        /** Counts connections, to ignore a QR sign-in that belonged to an earlier one. */
        private var connection = 0
        private var connects = 1
        private var retries = 0
        private var retrying = false
        private var reconnectAt = 0L
        private var scanError: Pair<Long, Exception>? = null
        private var deadline = 0L
        private var problem: SteamException? = null
        private var ended = false
        private var worker: Thread? = null
        @Volatile private var result: Result<T>? = null
        private var cancelledAt = 0L
        private var goodbyeAt = 0L

        // nanoTime: the device's clock can jump
        private fun now() = System.nanoTime() / 1_000_000

        private fun fail(p: SteamProblem, r: EResult? = null, cause: Throwable? = null) {
            if (ended) return
            problem = SteamException(p, r, cause)
            ended = true
        }

        fun run(setup: (SteamClient, CallbackManager) -> Unit): T {
            try {
                if (cancel.cancelled) throw SteamException(SteamProblem.CANCELLED)
                link.events = this
                setup(link.client, link.manager)
                onStep(SteamStep.Connecting)
                deadline = now() + if (scanning) times.scan else times.signIn
                link.connect()
                while (!ended) {
                    link.pump(times.pump)
                    while (!ended) (posted.poll() ?: break)()
                    if (!ended) { if (worker == null) tickSigningIn() else tickWorking() }
                }
            } finally {
                link.events = null
                connected = false
                link.disconnect()
                worker?.join()
            }
            result?.let { r ->
                val e = r.exceptionOrNull()
                if (e != null && cancel.cancelled) throw SteamException(SteamProblem.CANCELLED, cause = e)
                return r.getOrThrow()
            }
            throw problem!!
        }

        private fun tickSigningIn() {
            val now = now()
            val failed = scanError
            if (cancel.cancelled) fail(SteamProblem.CANCELLED)
            else if (now > deadline) fail(SteamProblem.TIMED_OUT)
            else if (failed != null && now - failed.first > times.scanError) fail(SteamProblem.SCAN_FAILED, cause = failed.second)
            else if (reconnectAt != 0L && now >= reconnectAt) {
                reconnectAt = 0L
                connects++
                link.connect()
            }
        }

        private fun tickWorking() {
            val now = now()
            if (goodbyeAt != 0L) { // work done: wait for Steam to close the connection, so the last messages arrive
                if (now - goodbyeAt > times.goodbye) ended = true
            } else if (cancel.cancelled) {
                if (cancelledAt == 0L) cancelledAt = now
                else if (now - cancelledAt > times.grace) ended = true
            }
        }

        override fun onConnected() {
            connected = true
            everConnected = true
            connection++
            val l = login
            if (l == null) scan() else {
                onStep(SteamStep.SigningIn)
                link.logOn(l)
            }
        }

        private fun scan() {
            val mine = connection
            thread(name = "steam-scan", isDaemon = true) { // blocks until approved
                try {
                    val l = link.scan { url -> post { if (mine == connection && connected && login == null) onStep(SteamStep.Scan(url)) } }
                    post { approved(l, mine) }
                } catch (e: Exception) {
                    // A dropped connection fails the scan too: give that news a moment to arrive first.
                    post { if (mine == connection && connected && login == null) scanError = now() to e }
                }
            }
        }

        private fun approved(l: SteamLogin, from: Int) {
            if (cancel.cancelled || login != null) return
            store!!.write(l) // at once: if the sign-in below fails on a busy server, no second scan is needed
            login = l
            scanError = null
            deadline = now() + times.signIn
            onStep(SteamStep.Approved)
            if (connected && from == connection) link.logOn(l) // else the next connection signs in with it
        }

        override fun onLoggedOn(result: EResult) {
            if (worker != null || ended) return
            when (LogonAnswer.of(result, retries)) {
                LogonAnswer.OK -> startWork()
                LogonAnswer.RETRY -> {
                    link.markServerBad()
                    retries++
                    retrying = true
                    onStep(SteamStep.TryingAnotherServer)
                    link.disconnect()
                }
                LogonAnswer.BUSY -> fail(SteamProblem.BUSY, result)
                LogonAnswer.LOGIN_BAD -> {
                    login?.let { store?.clearIf(it) }
                    fail(SteamProblem.SIGNED_OUT, result)
                }
                LogonAnswer.REFUSED -> fail(SteamProblem.REFUSED, result)
            }
        }

        private fun startWork() {
            onStep(SteamStep.Working)
            val scope = SteamScope(link.client, cancel) { connected }
            worker = thread(name = "steam-work", isDaemon = true) {
                result = runCatching { work(scope) }
                post {
                    goodbyeAt = now()
                    link.logOff()
                }
            }
        }

        override fun onDisconnected() {
            connected = false
            scanError = null
            if (ended) return
            if (worker != null) { ended = true; return }
            // While waiting for a scan, Steam drops the connection after about a minute: connect again for a new code.
            val scanDropped = scanning && everConnected && connects < MAX_CONNECTS
            if (retrying || scanDropped) {
                reconnectAt = now() + times.retry * maxOf(1, retries)
                if (!retrying) onStep(SteamStep.Connecting)
                retrying = false
            } else fail(SteamProblem.OFFLINE)
        }
    }

    companion object {
        private const val MAX_CONNECTS = 12

        /** Signs in without an account, for public information only. Never scans. */
        fun anonymous() = SteamSession(null, Times()) { JavaSteamLink(0, "") }
    }
}
