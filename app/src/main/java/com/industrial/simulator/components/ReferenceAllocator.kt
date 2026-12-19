package com.industrial.simulator.components

import com.industrial.simulator.model.Project

/** Auto-numbering (K1, K2, F1 ...) and uniqueness rules for references. */
object ReferenceAllocator {
    fun next(def: ComponentDefinition, project: Project): String {
        if (def.sharesReference) {
            if (def.type == "thermal_nc")
                return project.components.lastOrNull { it.type == "thermal3" || it.type == "thermal_unit" }?.reference ?: "F1"
            return project.components.lastOrNull { CoilTypes.isCoil(it.type) }?.reference ?: "K1"
        }
        val used = project.components.map { it.reference }.toSet()
        var n = 1
        while ("${def.prefix}$n" in used) n++
        return "${def.prefix}$n"
    }

    fun isFree(ref: String, excludeId: String?, project: Project): Boolean =
        project.components.none {
            it.id != excludeId && it.reference == ref && ComponentRegistry.get(it.type)?.sharesReference != true
        }
}
