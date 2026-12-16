package cn.edu.swun.badminton.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.edu.swun.badminton.data.AccountRepository
import cn.edu.swun.badminton.data.AddAccountResult
import cn.edu.swun.badminton.data.credential.mergeCredential
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountStatusPolicy
import cn.edu.swun.badminton.login.LoginDraft
import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.login.SamePersonDetector
import cn.edu.swun.badminton.network.UserInfoClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AccountsUiState(
    val accounts: List<Account> = emptyList(),
    val loading: Boolean = true,
)

sealed interface LoginCompletion {
    /**
     * [notice] 是登录成功后的补充提醒（目前只有「同一个人重复添加」），
     * 不阻止账号保存。
     */
    data class Success(
        val displayName: String,
        val notice: String? = null,
    ) : LoginCompletion

    data class Failed(val message: String) : LoginCompletion
}

class AccountsViewModel(
    private val repository: AccountRepository,
    private val userInfoClient: UserInfoClient,
) : ViewModel() {

    private val _state = MutableStateFlow(AccountsUiState())
    val state: StateFlow<AccountsUiState> = _state.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            runCatching { repository.normalizeInterruptedRelogins() }
                .onFailure { send("读取账号状态失败") }
            runCatching {
                repository.observeAccounts().collect { accounts ->
                    _state.update { it.copy(accounts = accounts, loading = false) }
                }
            }.onFailure { send("读取账号失败") }
        }
    }

    fun deleteAccount(account: Account) {
        viewModelScope.launch {
            runCatching { repository.deleteAccount(account.id) }
                .onSuccess { send("已删除「${account.displayName}」，本机凭证已清除") }
                .onFailure { send("删除失败，请重试") }
        }
    }

    fun renameAccount(account: Account, displayName: String) {
        viewModelScope.launch {
            runCatching { repository.renameAccount(account.id, displayName) }
                .onSuccess { updated ->
                    send(if (updated != null) "名字改好了" else "名字不能为空")
                }
                .onFailure { send("改名失败，请重试") }
        }
    }

    /** 一键清掉所有账号和本机加密凭证；WebView 存储由界面层一起清。 */
    fun clearAllCredentials() {
        viewModelScope.launch {
            runCatching { repository.deleteAllAccounts() }
                .onSuccess { send("所有账号和本机凭证都清掉了") }
                .onFailure { send("清除失败，请重试") }
        }
    }

    suspend fun prepareLogin(account: Account): LoginDraft = withContext(Dispatchers.IO) {
        val credential = runCatching { repository.credentialFor(account.id) }.getOrNull()
        runCatching { repository.markRelogging(account.id) }
        LoginDraft(
            accountId = account.id,
            displayName = account.displayName,
            studentId = account.studentId,
            password = credential?.password.orEmpty(),
            openId = credential?.openId,
            previousStatus = AccountStatusPolicy.afterRestart(account.status),
        )
    }

    fun cancelLogin(draft: LoginDraft) {
        val accountId = draft.accountId ?: return
        viewModelScope.launch {
            runCatching { repository.restoreStatus(accountId, draft.previousStatus) }
        }
    }

    suspend fun completeLogin(
        draft: LoginDraft,
        snapshot: LoginSnapshot,
    ): LoginCompletion = withContext(Dispatchers.IO) {
        runCatching {
            val token = snapshot.accessToken?.trim().orEmpty()
            if (token.isEmpty()) {
                return@runCatching LoginCompletion.Failed("学校没有返回登录凭证")
            }

            val profile = runCatching { userInfoClient.fetch(token) }.getOrNull()
            val profileStudentId = profile?.studentId?.trim()
            // 只比长度相同、全数字的学号；有些字段可能是内部 id，避免误拒。
            if (!profileStudentId.isNullOrEmpty() &&
                profileStudentId.all(Char::isDigit) &&
                profileStudentId.length == draft.studentId.length &&
                profileStudentId != draft.studentId
            ) {
                return@runCatching LoginCompletion.Failed("学校返回的学号与输入不一致，请重试")
            }

            // 同一个人的另一个账号：登录方式不同（微信/校内）或换了学号时，
            // 学校身份的 memberId/openId 会相同。只提醒，不阻止保存。
            val samePerson = runCatching {
                SamePersonDetector.findDuplicate(
                    candidateAccountId = draft.accountId,
                    candidateStudentId = draft.studentId,
                    candidateMemberId = profile?.memberId,
                    candidateOpenId = snapshot.openId ?: profile?.openId,
                    known = repository.identities(),
                )
            }.getOrNull()
            val notice = samePerson?.let(SamePersonDetector::warning)

            val existing = draft.accountId?.let {
                runCatching { repository.credentialFor(it) }.getOrNull()
            }
            val credential = mergeCredential(
                existing = existing,
                password = draft.password,
                accessToken = token,
                openId = snapshot.openId?.takeIf { it.isNotBlank() } ?: profile?.openId,
                refreshToken = snapshot.refreshToken,
                memberId = profile?.memberId,
                savedAt = System.currentTimeMillis(),
            )
            // 默认名固定「账号+学号后四位」；只有用户在添加页明确填了名字才用他的。
            // 学校资料名不再覆盖账号名，之后可以在账号页改。
            val name = draft.displayName

            if (draft.accountId == null) {
                when (val result = repository.addAccount(name, draft.studentId, credential)) {
                    is AddAccountResult.Added ->
                        LoginCompletion.Success(result.account.displayName, notice)
                    is AddAccountResult.Duplicate ->
                        LoginCompletion.Failed("这个学号已经加过了")
                    AddAccountResult.InvalidStudentId ->
                        LoginCompletion.Failed("学号格式不对")
                }
            } else {
                val account = repository.reloginSucceeded(draft.accountId, credential)
                if (account != null) {
                    LoginCompletion.Success(account.displayName, notice)
                } else {
                    LoginCompletion.Failed("账号已经被删掉了")
                }
            }
        }.getOrElse {
            LoginCompletion.Failed("保存登录凭证失败")
        }
    }

    private suspend fun send(message: String) {
        _events.send(message)
    }

    companion object {
        fun factory(
            repository: AccountRepository,
            userInfoClient: UserInfoClient,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AccountsViewModel(repository, userInfoClient) }
        }
    }
}
