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
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.BorderStroke
import com.mustwake.alarm.ui.theme.MustWakePalette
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
            Text("A MORE INTENTIONAL MORNING", style = MaterialTheme.typography.labelMedium, color = MustWakePalette.Terracotta, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("MustWake", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = MustWakePalette.Cocoa)
            Spacer(Modifier.height(8.dp))
            Text(
                if (createAccount) "Create your account to keep your history safe."
                else "Sign in to restore your wake-up history.",
                style = MaterialTheme.typography.bodyMedium,
                color = MustWakePalette.MutedCocoa
            )
            Spacer(Modifier.height(30.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Email") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MustWakePalette.Terracotta,
                    unfocusedBorderColor = MustWakePalette.Border,
                    focusedLabelColor = MustWakePalette.Terracotta
                )
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Password (minimum 8 characters)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MustWakePalette.Terracotta,
                    unfocusedBorderColor = MustWakePalette.Border,
                    focusedLabelColor = MustWakePalette.Terracotta
                )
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
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MustWakePalette.Terracotta,
                    contentColor = Color.White,
                    disabledContainerColor = MustWakePalette.Nude,
                    disabledContentColor = MustWakePalette.MutedCocoa
                ),
                modifier = Modifier.height(54.dp)
            ) {
                if (loading) CircularProgressIndicator()
                else Text(if (createAccount) "Create account" else "Continue with Email")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    message = null
                    try {
                        // Use Supabase OAuth in the browser; the mustwake:// callback
                        // returns the authorization code to MainActivity for PKCE exchange.
                        SupabaseAuthRepository.startGoogleSignIn(context)
                    } catch (error: Exception) {
                        message = error.message ?: "Could not start Google sign-in."
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MustWakePalette.Border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MustWakePalette.DeepTerracotta),
                modifier = Modifier.height(54.dp)
            ) {
                Text("Continue with Google", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = {
                createAccount = !createAccount
                message = null
            }) {
                Text(if (createAccount) "Already have an account? Sign in" else "New here? Create an account", color = MustWakePalette.Terracotta, fontWeight = FontWeight.SemiBold)
            }
            message?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                "Your account keeps cloud history separate. Local alarms and recognition remain on this device.",
                color = MustWakePalette.MutedCocoa,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
