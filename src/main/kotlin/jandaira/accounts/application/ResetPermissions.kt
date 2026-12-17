package jandaira.accounts.application

import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.ResetPermissionHash

interface ResetPermissions {
    fun generate(): ResetPermission

    fun hash(permission: ResetPermission): ResetPermissionHash
}
