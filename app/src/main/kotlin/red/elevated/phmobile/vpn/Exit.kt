package red.elevated.phmobile.vpn

import android.net.Network

/** A way to the internet that works right now. */
internal sealed interface Exit {
    /** Android's VPN with the user's WireGuard file. */
    class WireGuard(val network: Network) : Exit
    /** Tor's SOCKS proxy on the phone. */
    class Tor(val port: Int) : Exit
}

internal class ExitException(val problem: VpnProblem) : Exception(problem.name)
