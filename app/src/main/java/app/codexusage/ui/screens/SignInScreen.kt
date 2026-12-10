package app.codexusage.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codexusage.R
import app.codexusage.auth.LoginError
import app.codexusage.auth.LoginState
import app.codexusage.ui.BackTopBar
import app.codexusage.ui.MainViewModel
import app.codexusage.ui.SectionCard
import app.codexusage.ui.UsageText
import app.codexusage.ui.openOfficialPage
import app.codexusage.usage.Countdown

const val DEVICE_AUTH_HELP_URL = "https://chatgpt.com/#settings/Security"

@Composable
fun SignInScreen(viewModel: MainViewModel, onDone: () -> Unit) {
    val state by viewModel.login.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SecureWindow()
    // System back must stop polling too, not just leave the screen.
    BackHandler {
        viewModel.cancelSignIn()
        onDone()
    }

    LaunchedEffect(state) {
        if (state is LoginState.Success) {
            viewModel.resetSignIn()
            onDone()
        }
    }

    Scaffold(topBar = {
        BackTopBar(stringResource(R.string.sign_in_title)) {
            viewModel.cancelSignIn()
            onDone()
        }
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (val s = state) {
                LoginState.Idle, is LoginState.Success -> Intro(onStart = viewModel::startSignIn)
                LoginState.RequestingCode, LoginState.Exchanging -> Progress(
                    stringResource(if (s == LoginState.Exchanging) R.string.sign_in_finishing else R.string.sign_in_requesting),
                )
                is LoginState.AwaitingApproval -> {
                    SectionCard {
                        Text(stringResource(R.string.sign_in_step_open), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { openOfficialPage(context, s.verificationUrl) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sign_in_open_page))
                        }
                        Text(
                            s.verificationUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SectionCard {
                        Text(stringResource(R.string.sign_in_step_code), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            s.userCode,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 30.sp,
                            letterSpacing = 3.sp,
                            modifier = Modifier.semantics {
                                contentDescription = s.userCode.toCharArray().joinToString(" ")
                            },
                        )
                        OutlinedButton(onClick = { copyCode(context, s.userCode) }) {
                            Icon(painterResource(R.drawable.ic_copy), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sign_in_copy_code))
                        }
                        Text(
                            stringResource(R.string.sign_in_code_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.sign_in_waiting),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        val remaining = Countdown.between(now, s.expiresAt.epochSecond)
                        if (remaining is Countdown.Remaining) {
                            Text(
                                stringResource(R.string.sign_in_expires_in, UsageText.duration(context, remaining)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = viewModel::cancelSignIn) { Text(stringResource(R.string.action_cancel)) }
                    }
                }
                is LoginState.Failed -> SectionCard {
                    Text(stringResource(R.string.sign_in_failed), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Text(loginErrorText(s.error), style = MaterialTheme.typography.bodyMedium)
                    s.detail?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (s.error == LoginError.DEVICE_AUTH_DISABLED) {
                        OutlinedButton(onClick = { openOfficialPage(context, DEVICE_AUTH_HELP_URL) }) {
                            Text(stringResource(R.string.open_security_settings))
                        }
                    }
                    Row {
                        Button(onClick = viewModel::startSignIn) { Text(stringResource(R.string.action_retry)) }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = viewModel::cancelSignIn) { Text(stringResource(R.string.action_cancel)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Intro(onStart: () -> Unit) {
    SectionCard {
        Text(stringResource(R.string.sign_in_intro), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.sign_in_steps), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.sign_in_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SectionCard {
        Text(stringResource(R.string.device_auth_enable_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.device_auth_enable_body), style = MaterialTheme.typography.bodyMedium)
    }
    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sign_in_start)) }
}

@Composable
private fun Progress(text: String) {
    SectionCard {
        Text(text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun loginErrorText(error: LoginError): String = stringResource(
    when (error) {
        LoginError.NOT_CONFIGURED -> R.string.not_configured_body
        LoginError.DEVICE_AUTH_DISABLED -> R.string.login_error_device_disabled
        LoginError.EXPIRED -> R.string.login_error_expired
        LoginError.NETWORK -> R.string.login_error_network
        LoginError.RATE_LIMITED -> R.string.login_error_rate_limited
        LoginError.SERVER -> R.string.login_error_server
        LoginError.REJECTED -> R.string.login_error_rejected
        LoginError.INVALID_RESPONSE -> R.string.login_error_invalid
        LoginError.SECURE_STORAGE -> R.string.error_secure_storage
    },
)

private fun copyCode(context: Context, code: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(context.getString(R.string.sign_in_code_label), code)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
}

/** Keeps the one-time sign-in code out of screenshots and the recent-apps preview. */
@Composable
private fun SecureWindow() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
