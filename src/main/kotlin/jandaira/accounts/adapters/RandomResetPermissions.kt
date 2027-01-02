package jandaira.accounts.adapters

import jakarta.enterprise.context.ApplicationScoped
import jandaira.accounts.application.ResetPermissions
import jandaira.accounts.domain.ResetPermission
import jandaira.accounts.domain.ResetPermissionHash

@ApplicationScoped
class RandomResetPermissions : ResetPermissions {
    override fun generate() = ResetPermission(RandomCodes.generate())

    override fun hash(permission: ResetPermission) = ResetPermissionHash(RandomCodes.hash(permission.value))
}
