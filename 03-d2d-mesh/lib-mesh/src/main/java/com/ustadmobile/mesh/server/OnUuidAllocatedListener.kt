package com.ustadmobile.mesh.server

import java.util.UUID

fun interface OnUuidAllocatedListener {

    operator fun invoke(uuid: UUID)

}
