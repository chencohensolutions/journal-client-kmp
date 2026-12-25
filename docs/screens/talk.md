# Talk

Settings › Backup › **Talk** (Dec 25, 2026; Android): the pictures, videos and voice messages of the user's chats in the
Talk app are kept in their journal, readable, with no key to keep. The user's Talk server delivers them to the journal
server by itself; this app only lets it in, shows how it stands, and ends it. The server's side: journal-server-go
docs/talk.md; Talk's: push-to-talk-kmp docs/screens/backup.md. iOS isn't built yet ([ios-todo.md](../ios-todo.md)).

What came is in the library like any other file, under the source **Talk** (`folder:talk`), which can be hidden as any
source can (Settings › Private); voice messages are among the voice messages.

## Backup's row

The top card's last row, also with backup off, once the server answered `talkLink` (an older server shows no row):
"1,234 files from your chats", or "Keep your Talk chats' pictures, videos and voice messages here".

## The page (route `talk`)

- **Not connected**: what it is, and **Let Talk back up here**. It asks "Let Talk back up here?" first (a
  `ConfirmSheet`): Talk's server only adds files, and can't see or change anything else.
- **From Talk**: its Settings › Backup › Connect Journal opens `journal://talk`, which opens this page with the question
  showing. The link holds nothing, so any app or page opening it can only show the question.
- **Yes** asks for the phone's own lock (fingerprint, face or PIN, where the phone has one), then makes an invite (`talkInvite`) and opens Talk with its link (`ptt://journal?…`, only ever to Talk's own app, so
  no other app can take the code). Back here meanwhile: **Open Talk**, and the same link as a QR code for Talk on
  another phone, with its time left (10 minutes, once); too old, **Make a new one**. The page asks every 3 s until
  Talk's server used it, every 30 s otherwise (`TalkController.watch`).
- **Connected**: "dana's Talk is connected", the files that came and when the last did, **Connect again** (the question
  then says that the account connected now is replaced) and **Disconnect** (a `ConfirmSheet`; what came stays).
- "Your server can't keep Talk chats yet" on an older server.

## One photo, not two

A photo sent in Talk is often in the phone's own backup too. The server keeps one when both have the same sha256. But
Android takes the location out of what it gives other apps, so what Talk sends of a photo with a location is another
file. So while a Talk account is connected, backup also tells the server what each photo and video with a location is
without it (`StartUploadInput.withoutLocation`: the sha256 and size of Android's redacted copy,
`MediaStore.getRedactedUri`):

- with each upload, and
- after each run, for files the server has already, at most 5 minutes a run (`BackupEngine.tellWithoutLocation`). Each is
  read twice, once; the ledger's table `without_location` keeps what it is and whether the server was told.

The server then keeps the phone's whole file in place of Talk's, whichever came first. A photo that can't be read so is
backed up as always, and tried again on the next run.
