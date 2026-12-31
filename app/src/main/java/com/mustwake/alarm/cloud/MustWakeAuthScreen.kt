package com.mustwake.alarm.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.CustomCredential
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.SecureRandom
import java.security.MessageDigest
import android.util.Base64
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun MustWakeAuthScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var createAccount by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("MustWake", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                if (createAccount) "Create your account to keep your history safe."
                else "Sign in to restore your wake-up history.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(28.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Email") },
                singleLine = true
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Password (minimum 8 characters)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    loading = true
                    message = null
                    scope.launch {
                        val result = if (createAccount) {
                            SupabaseAuthRepository.signUp(context, email, password)
                        } else {
                            SupabaseAuthRepository.signIn(context, email, password)
                        }
                        message = result.message
                        loading = false
                    }
                },
                enabled = !loading && email.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (loading) CircularProgressIndicator()
                else Text(if (createAccount) "Create account" else "Continue with Email")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    loading = true
                    message = null
                    scope.launch {
                        try {
                            // Supabase expects the raw nonce, while Google must receive its SHA-256 hash.
                            val nonceBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                            val rawNonce = Base64.encodeToString(
                                nonceBytes,
                                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                            )
                            val hashedNonce = MessageDigest.getInstance("SHA-256")
                                .digest(rawNonce.toByteArray(Charsets.UTF_8))
                                .joinToString("") { byte -> "%02x".format(byte) }
                            val googleOption = GetGoogleIdOption.Builder()
                                .setFilterByAuthorizedAccounts(false)
                                .setServerClientId(com.mustwake.alarm.BuildConfig.GOOGLE_WEB_CLIENT_ID)
                                .setNonce(hashedNonce)
                                .setAutoSelectEnabled(false)
                                .build()
                            val request = GetCredentialRequest.Builder()
                                .addCredentialOption(googleOption)
                                .build()
                            val credentialManager = CredentialManager.create(context)
                            val response = credentialManager.getCredential(
                                context = context,
                                request = request
                            )
                            val credential = response.credential
                            if (credential !is CustomCredential ||
                                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                            ) {
                                error("Google returned an unsupported sign-in credential.")
                            }
                            val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                            val result = SupabaseAuthRepository.signInWithGoogleIdToken(
                                context = context,
                                idToken = googleCredential.idToken,
                                nonce = rawNonce
                            )
                            message = result.message
                        } catch (error: androidx.credentials.exceptions.GetCredentialCancellationException) {
                            message = "Google sign-in was cancelled."
                        } catch (error: Exception) {
                            message = error.message ?: "Google sign-in failed."
                        } finally {
                            loading = false
                        }
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Continue with Google")
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = {
                createAccount = !createAccount
                message = null
            }) {
                Text(if (createAccount) "Already have an account? Sign in" else "New here? Create an account")
            }
            message?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                "Your account keeps cloud history separate. Local alarms and recognition remain on this device.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
