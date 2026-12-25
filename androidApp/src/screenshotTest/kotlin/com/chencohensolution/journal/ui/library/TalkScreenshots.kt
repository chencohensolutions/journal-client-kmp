package com.chencohensolution.journal.ui.library

import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.chencohensolution.journal.talk.TalkInvite
import com.chencohensolution.journal.talk.TalkLink
import com.chencohensolution.journal.talk.TalkState

// Settings › Backup › Talk. See docs/screens/talk.md.

private val none = TalkState(loaded = true)

@PreviewTest
@Preview(name = "light", device = "spec:width=390dp,height=844dp,dpi=420", showBackground = true)
@Preview(name = "dark", device = "spec:width=390dp,height=844dp,dpi=420", showBackground = true, uiMode = UI_MODE_NIGHT_YES)
@Composable
fun TalkNotConnected() = Screen { TalkScreen(none, 0, asked = false, TalkActions(), back = {}) }

@PreviewTest
@Preview(name = "light", device = "spec:width=390dp,height=844dp,dpi=420", showBackground = true)
@Preview(name = "dark", device = "spec:width=390dp,height=844dp,dpi=420", showBackground = true, uiMode = UI_MODE_NIGHT_YES)
@Composable
fun TalkInviteWaits() = Screen {
    TalkScreen(none.copy(invite = TalkInvite("ptt://journal?code=AB12&address=https://journal.example.com", "AB12", 600_000)), 60_000, asked = false, TalkActions(), back = {})
}

@PreviewTest
@Preview(name = "light", device = "spec:width=390dp,height=844dp,dpi=420", showBackground = true)
@Preview(name = "dark", device = "spec:width=390dp,height=844dp,dpi=420", showBackground = true, uiMode = UI_MODE_NIGHT_YES)
@Composable
fun TalkConnected() = Screen { TalkScreen(none.copy(link = TalkLink("dana", 0, 1_234, null)), 0, asked = false, TalkActions(), back = {}) }
