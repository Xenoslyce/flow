package io.github.aedev.flow.data.local

import java.util.UUID

/** A fresh anonymous SponsorBlock user id: a random UUID without its dashes, as SponsorBlock expects. */
internal fun newSponsorBlockUserId(): String = UUID.randomUUID().toString().replace("-", "")
