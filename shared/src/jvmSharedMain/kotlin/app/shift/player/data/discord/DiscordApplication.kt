package app.shift.player.data.discord

/**
 * The Discord application behind the phone and desktop presence.
 *
 * Discord reads more off this id than the code suggests. The local socket on
 * the desktop titles the activity with the application's registered name, some
 * Discord surfaces do the same for a gateway activity that carries it, and an
 * activity with no `large_image` shows the application's icon. Both come from
 * Shift's own developer portal entry, so change the name or icon there, not here.
 */
object DiscordApplication {
    const val ID = "1583022420229361718"
}
