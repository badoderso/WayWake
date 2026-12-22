// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.update

import android.content.Context

/** F-Droid builds leave installation and updates to the repository client. */
object FlavorUpdateInstaller {
    val supportsInAppInstall: Boolean = false

    suspend fun downloadAndInstall(
        context: Context,
        release: UpdateRelease,
        onProgress: (Float) -> Unit = {}
    ): Result<Unit> {
        return Result.failure(
            UnsupportedOperationException(
                "Updates werden über F-Droid / IzzyOnDroid verwaltet."
            )
        )
    }
}
