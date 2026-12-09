package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.ApiTokenKind
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load

/** The API tokens: `stk` and `ft` rows, swipe or tap to revoke, and the way to the dashboard to mint one. */
internal fun LazyListScope.tokens(
    tokens: Load<List<ApiTokenInfo>>,
    actions: SettingsActions,
) {
    item { Header(R.string.settings_tokens) }
    when (tokens) {
        Load.Loading -> item { CircularProgressIndicator() }
        is Load.Failed -> item { FailureText(tokens.failure) }
        is Load.Ready -> {
            if (tokens.value.isEmpty()) item { Text(stringResource(R.string.settings_tokens_none)) }
            items(tokens.value, key = ApiTokenInfo::id) { TokenRow(it, actions::revoke) }
        }
    }
    item { WideButton(R.string.settings_token_create, actions::createToken) }
}

@OptIn(ExperimentalMaterial3Api::class) // SwipeToDismissBox is still experimental in Material 3.
@Composable
private fun TokenRow(
    token: ApiTokenInfo,
    onRevoke: (String) -> Unit,
) {
    val swipe = rememberSwipeToDismissBoxState()
    val revoke = stringResource(R.string.settings_token_revoke, token.name)
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {},
        enableDismissFromStartToEnd = false,
        onDismiss = { value -> if (value == SwipeToDismissBoxValue.EndToStart) onRevoke(token.id) },
    ) {
        ListItem(
            headlineContent = { Text(token.name) },
            supportingContent = {
                Text(
                    stringResource(
                        when (token.kind) {
                            ApiTokenKind.Talos -> R.string.settings_token_kind_stk
                            ApiTokenKind.Legacy -> R.string.settings_token_kind_ft
                        },
                    ) + " · " + token.createdAt.take(DATE_LENGTH),
                )
            },
            // The swipe has a button twin, so TalkBack and keyboard users can revoke too.
            trailingContent = {
                IconButton(onClick = { onRevoke(token.id) }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = revoke)
                }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

/** `2026-12-08T10:00:00Z` shows as `2026-12-08`. */
private const val DATE_LENGTH = 10
