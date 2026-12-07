package com.infinite.progress.ui.screen.giscus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.GiscusConfig
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GiscusViewModel : ViewModel() {
    val config: StateFlow<GiscusConfig?> =
        ServiceLocator.giscusRepository.config.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 页面加载完把登录 Cookie 存下来：覆盖安装后能恢复，不用重新登录。 */
    fun persistCookies(github: String?, giscus: String?) {
        viewModelScope.launch { ServiceLocator.settingsRepository.saveGitHubCookies(github, giscus) }
    }
}
