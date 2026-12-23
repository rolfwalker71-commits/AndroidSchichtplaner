package ch.rolfwalker.shiftplanner

import android.app.Application
import android.content.Context
import ch.rolfwalker.shiftplanner.core.SharedPlanStore
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.data.PlanShare
import ch.rolfwalker.shiftplanner.services.NotificationService
import ch.rolfwalker.shiftplanner.services.ServerSync
import ch.rolfwalker.shiftplanner.services.SyncCoordinator

class ShiftplannerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ensureInit(this)
    }

    companion object {
        @Volatile private var initialised = false
        lateinit var context: Context
            private set

        /** Idempotent – widgets and receivers may run before any activity. */
        fun ensureInit(ctx: Context) {
            if (initialised) return
            synchronized(this) {
                if (initialised) return
                context = ctx.applicationContext
                Settings.init(context)
                ShiftImages.init(context)
                Store.init(context)
                SharedPlanStore.init(context)
                // Remove burnt-in black/white image corners once (RootView.swift).
                ch.rolfwalker.shiftplanner.ai.ImageCornerCleaner.migrate(Store.types)
                ServerSync.init(context)
                Store.onChange = { SyncCoordinator.run(context); ServerSync.onLocalChange(context) }
                NotificationService.createChannels(context)
                PlanShare.install(context)
                initialised = true
                ServerSync.schedule(context)
            }
        }
    }
}
