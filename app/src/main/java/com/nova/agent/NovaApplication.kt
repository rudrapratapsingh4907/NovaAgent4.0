package com.nova.agent

import android.app.Application
import com.nova.agent.agent.AgentController

class NovaApplication : Application() {
    lateinit var controller: AgentController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = AgentController(this)
    }
}
