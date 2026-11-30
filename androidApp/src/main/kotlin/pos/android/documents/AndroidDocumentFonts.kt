package pos.android.documents

import android.content.Context
import android.graphics.Typeface

private val documentFonts = java.util.concurrent.ConcurrentHashMap<Boolean, Typeface>()

/** The installed Compose resources ship these fonts for offline use. */
internal fun androidDocumentFont(context: Context, bold: Boolean = false): Typeface = documentFonts.getOrPut(bold) { Typeface.createFromAsset(
    context.assets,
    "composeResources/pos.shared.generated.resources/font/ibm_plex_sans_${if (bold) "semibold" else "regular"}.ttf",
) }
