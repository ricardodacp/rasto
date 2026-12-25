package pt.rasto.app

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/** The words in `res/values*`, for code without a Context at hand: enums, data classes, workers. */
@SuppressLint("StaticFieldLeak") // The application context lives as long as the process.
object Strings {
    private lateinit var appContext: Context

    /**
     * The language of the words on screen, which is English when the phone's has no translation.
     */
    val locale: Locale
        get() = Locale.forLanguageTag(this[R.string.language_tag])

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    operator fun get(@StringRes id: Int, vararg args: Any?): String =
        if (args.isEmpty()) appContext.getString(id) else appContext.getString(id, *args)

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
        appContext.resources.getQuantityString(id, count, *args)
}
