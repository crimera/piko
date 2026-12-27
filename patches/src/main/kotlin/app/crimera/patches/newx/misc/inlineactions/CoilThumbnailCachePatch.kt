package app.crimera.patches.newx.misc.inlineactions

import app.crimera.bytecode.Target
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.MEDIA_THUMBNAIL_LOADER_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val COIL_SCOPE = "Lcoil3/"
private const val MEMORY_CACHE_SCOPE = "Lcoil3/memory/"
private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val MAP_DESCRIPTOR = "Ljava/util/Map;"
private const val SET_DESCRIPTOR = "Ljava/util/Set;"
private const val LINKED_MAP_DESCRIPTOR = "Ljava/util/LinkedHashMap;"
private const val MAP_KEY_SET_DESCRIPTOR = "$MAP_DESCRIPTOR->keySet()$SET_DESCRIPTOR"

/** Set implementations from the platform classpath, which is not part of the app dex files. */
private val SET_IMPLEMENTATION_DESCRIPTORS =
    setOf(
        "Ljava/util/AbstractSet;",
        "Ljava/util/HashSet;",
        "Ljava/util/LinkedHashSet;",
        "Ljava/util/SortedSet;",
        "Ljava/util/NavigableSet;",
        "Ljava/util/TreeSet;",
        "Ljava/util/concurrent/ConcurrentSkipListSet;",
        "Ljava/util/concurrent/CopyOnWriteArraySet;",
    )
private const val INTEGER_DESCRIPTOR = "I"
private const val BOOLEAN_DESCRIPTOR = "Z"
private const val BITMAP_DESCRIPTOR = "Landroid/graphics/Bitmap;"
private const val ATOMIC_REFERENCE_DESCRIPTOR =
    "Ljava/util/concurrent/atomic/AtomicReference;"
private const val CACHED_THUMBNAIL_HELPER = "getCachedThumbnail"
private const val CACHED_THUMBNAIL_DIAGNOSTICS_HELPER = "logCoilLookupDiagnostics"
private const val COIL_DIAGNOSTICS_STATE_DESCRIPTOR =
    "$MEDIA_THUMBNAIL_LOADER_DESCRIPTOR->logCoilLookupState" +
        "($INTEGER_DESCRIPTOR$STRING_DESCRIPTOR)V"
private const val CACHED_THUMBNAIL_LOCAL_REGISTER_COUNT = 12

internal val newXThumbnailCachePatch =
    patch(default = false) {
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch)

        execute {
            patchCoilThumbnailBridge(resolveCoilThumbnailRuntime())
        }
    }

/** Finds Coil's process-wide image-loader factory without naming an obfuscated Coil class. */
private object CoilImageLoaderProviderFingerprint : Fingerprint(
    definingClass = COIL_SCOPE,
    parameters = listOf(CONTEXT_DESCRIPTOR),
    filters = listOf(
        methodCall(
            definingClass = ATOMIC_REFERENCE_DESCRIPTOR,
            name = "get",
            parameters = emptyList(),
            returnType = OBJECT_DESCRIPTOR,
        ),
        methodCall(
            definingClass = ATOMIC_REFERENCE_DESCRIPTOR,
            name = "compareAndSet",
            parameters = listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR),
            returnType = BOOLEAN_DESCRIPTOR,
        ),
    ),
    custom = { method, _ ->
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType.startsWith(COIL_SCOPE)
    },
)

/** Scopes the concrete loader getter to the resolved loader contract or its implementation. */
private fun coilImageLoaderMemoryCacheFingerprint(imageLoaderDescriptor: String) = Fingerprint(
    definingClass = COIL_SCOPE,
    parameters = emptyList(),
    custom = { method, classDef ->
        val owner = classDef.type
        val isResolvedLoaderOwner =
            owner == imageLoaderDescriptor ||
                classDef.interfaces.any { it.toString() == imageLoaderDescriptor }

        !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.isEmpty() &&
            isResolvedLoaderOwner &&
            method.returnType.startsWith(MEMORY_CACHE_SCOPE)
    },
)

/** Finds the stable Coil image-to-Bitmap conversion by its public image ABI. */
private fun coilBitmapConverterFingerprint(imageDescriptor: String) = Fingerprint(
    definingClass = COIL_SCOPE,
    parameters = listOf(imageDescriptor),
    returnType = BITMAP_DESCRIPTOR,
    filters = listOf(
        methodCall(smali = "$imageDescriptor->getWidth()$INTEGER_DESCRIPTOR"),
        methodCall(smali = "$imageDescriptor->getHeight()$INTEGER_DESCRIPTOR"),
    ),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

private data class CoilStrongMapFields(
    val wrapperField: FieldReference,
    val wrapperDescriptor: String,
    val mapField: FieldReference,
)

private data class CoilThumbnailRuntime(
    val provider: MethodReference,
    val loaderOwner: String,
    val loader: MethodReference,
    val strongMapFields: CoilStrongMapFields,
    val memoryLookup: MethodReference,
    val strongCacheField: FieldReference,
    val weakCacheField: FieldReference,
    val mapBackingField: FieldReference,
    val keyDescriptor: String,
    val keyStringField: FieldReference,
    val imageField: FieldReference,
    val converter: MethodReference,
)

private fun patchCoilThumbnailBridge(runtime: CoilThumbnailRuntime) {
    val diagnosticsReference =
        methodReference(
            "$MEDIA_THUMBNAIL_LOADER_DESCRIPTOR->$CACHED_THUMBNAIL_DIAGNOSTICS_HELPER" +
                "(Ljava/lang/String;IIIII)V",
        )
    mutableClassDefBy(MEDIA_THUMBNAIL_LOADER_DESCRIPTOR).replaceBridge(
        name = CACHED_THUMBNAIL_HELPER,
        parameters = "$OBJECT_DESCRIPTOR$STRING_DESCRIPTOR",
        returnType = OBJECT_DESCRIPTOR,
        minLocals = CACHED_THUMBNAIL_LOCAL_REGISTER_COUNT,
    ) { helper ->
        val messageRegister = helper.p0Register + 1
        val noneLabel = "piko_newx_cached_thumbnail_none"
        val loopLabel = "piko_newx_cached_thumbnail_loop"
        val sampleLabel = "piko_newx_cached_thumbnail_sample"
        (5..9).forEach { register -> constInt(register, 0) }
        constInt(10, 1)
        constInt(11, 0)
        ifEqz(helper.p0Register, Target.Local(noneLabel))
        ifEqz(messageRegister, Target.Local(noneLabel))
        checkCast(helper.p0Register, CONTEXT_DESCRIPTOR)
        invokeStatic(runtime.provider, helper.p0Register)
        moveResult(0, OBJECT_DESCRIPTOR)
        checkCast(0, runtime.loaderOwner)
        invokeVirtual(runtime.loader, 0)
        moveResult(0, OBJECT_DESCRIPTOR)
        constInt(10, 2)
        ifEqz(0, Target.Local(noneLabel))

        // 12.30 merges splitcompat into the strong-cache class, so its no-arg Set method
        // lists APK files instead of cache keys. Read the internal LinkedHashMapCache map;
        // the wrapper cast is required because the wrapper field is dex-typed as Object.
        iget(1, 0, runtime.strongCacheField)
        iget(1, 1, runtime.strongMapFields.wrapperField)
        checkCast(1, runtime.strongMapFields.wrapperDescriptor)
        iget(1, 1, runtime.strongMapFields.mapField)
        checkCast(1, MAP_DESCRIPTOR)
        invokeInterface(methodReference(MAP_KEY_SET_DESCRIPTOR), 1)
        moveResult(1, SET_DESCRIPTOR)

        newInstance(2, "Ljava/util/LinkedHashSet;")
        invokeDirect(methodReference("Ljava/util/LinkedHashSet;-><init>(Ljava/util/Collection;)V"), 2, 1)
        iget(1, 0, runtime.weakCacheField)
        iget(1, 1, runtime.mapBackingField)
        checkCast(1, LINKED_MAP_DESCRIPTOR)
        invokeVirtual(methodReference("Ljava/util/LinkedHashMap;->keySet()Ljava/util/Set;"), 1)
        moveResult(1, OBJECT_DESCRIPTOR)
        invokeInterface(methodReference("Ljava/util/Set;->addAll(Ljava/util/Collection;)Z"), 2, 1)
        invokeInterface(methodReference("Ljava/util/Set;->size()I"), 2)
        moveResult(5, INTEGER_DESCRIPTOR)
        (6..9).forEach { register -> constInt(register, 0) }
        invokeInterface(methodReference("Ljava/util/Set;->iterator()Ljava/util/Iterator;"), 2)
        moveResult(1, OBJECT_DESCRIPTOR)
        constInt(10, 3)

        label(loopLabel)
        invokeInterface(methodReference("Ljava/util/Iterator;->hasNext()Z"), 1)
        moveResult(2, BOOLEAN_DESCRIPTOR)
        ifEqz(2, Target.Local(noneLabel))
        invokeInterface(methodReference("Ljava/util/Iterator;->next()Ljava/lang/Object;"), 1)
        moveResult(2, OBJECT_DESCRIPTOR)
        checkCast(2, runtime.keyDescriptor)
        iget(3, 2, runtime.keyStringField)
        ifNez(11, Target.Local(sampleLabel))
        move(11, 3, STRING_DESCRIPTOR)
        label(sampleLabel)
        invokeVirtual(methodReference("Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z"), 3, messageRegister)
        moveResult(3, BOOLEAN_DESCRIPTOR)
        ifEqz(3, Target.Local(loopLabel))
        intAddLiteral8(6, 6, 1)
        invokeVirtual(runtime.memoryLookup, 0, 2)
        moveResult(2, OBJECT_DESCRIPTOR)
        ifEqz(2, Target.Local(loopLabel))
        intAddLiteral8(7, 7, 1)
        iget(2, 2, runtime.imageField)
        ifEqz(2, Target.Local(loopLabel))
        intAddLiteral8(8, 8, 1)
        invokeStatic(runtime.converter, 2)
        moveResult(2, OBJECT_DESCRIPTOR)
        ifEqz(2, Target.Local(noneLabel))
        intAddLiteral8(9, 9, 1)
        move(4, messageRegister, OBJECT_DESCRIPTOR)
        invokeStatic(diagnosticsReference, 4, 5, 6, 7, 8, 9)
        returnObject(2)

        label(noneLabel)
        invokeStatic(methodReference(COIL_DIAGNOSTICS_STATE_DESCRIPTOR), 10, 11)
        move(4, messageRegister, OBJECT_DESCRIPTOR)
        invokeStatic(diagnosticsReference, 4, 5, 6, 7, 8, 9)
        constInt(0, 0)
        returnObject(0)
    }
}

private fun requireClassDef(descriptor: String, label: String): ClassDef =
    classDefByOrNull(descriptor)
        ?: throw PatchException("$label class definition was not found: $descriptor")

private fun resolveCoilThumbnailRuntime(): CoilThumbnailRuntime {
    val provider = requireExactlyOne(
        "Coil image-loader provider",
        CoilImageLoaderProviderFingerprint.scopedMatchAllOrNull().orEmpty(),
    ).originalMethod
    val loader = requireExactlyOne(
        "Coil image-loader memory-cache getter",
        coilImageLoaderMemoryCacheFingerprint(provider.returnType)
            .scopedMatchAllOrNull()
            .orEmpty(),
    ).originalMethod
    val memoryCacheClass = requireClassDef(loader.returnType, "Coil memory-cache")

    val memoryLookup = resolveMemoryLookup(memoryCacheClass)
    val keyDescriptor = memoryLookup.parameterTypes.single().toString()
    val keyClass = requireClassDef(keyDescriptor, "Coil memory-cache key")
    val valueClass = requireClassDef(memoryLookup.returnType, "Coil memory-cache value")

    val strongCacheField = requireExactlyOne(
        "Coil strong memory-cache field",
        memoryCacheClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                hasCacheKeyAccessor(field.type)
        },
    )
    val weakCacheField = requireExactlyOne(
        "Coil weak memory-cache field",
        memoryCacheClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type != OBJECT_DESCRIPTOR &&
                field.toString() != strongCacheField.toString() &&
                hasWeakCacheBackingShape(field.type)
        },
    )
    val weakCacheClass = requireClassDef(weakCacheField.type, "Coil weak memory-cache")
    val mapBackingField = requireExactlyOne(
        "Coil weak memory-cache backing field",
        weakCacheClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type == OBJECT_DESCRIPTOR
        },
    )
    val keyStringField = requireExactlyOne(
        "Coil memory-cache key string field",
        keyClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type == STRING_DESCRIPTOR
        },
    )
    val imageField = requireExactlyOne(
        "Coil memory-cache image field",
        valueClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                isCoilImageType(field.type)
        },
    )

    val strongMapFields = resolveCoilStrongMapFields(memoryLookup, strongCacheField)
        ?: throw PatchException("NewX Coil strong-cache map fields were not resolved in $memoryLookup")
    val converter = requireExactlyOne(
        "Coil image-to-Bitmap converter",
        coilBitmapConverterFingerprint(imageField.type)
            .scopedMatchAllOrNull()
            .orEmpty(),
    ).originalMethod

    return CoilThumbnailRuntime(
        provider = provider,
        loaderOwner = loader.definingClass,
        loader = loader,
        strongMapFields = strongMapFields,
        memoryLookup = memoryLookup,
        strongCacheField = strongCacheField,
        weakCacheField = weakCacheField,
        mapBackingField = mapBackingField,
        keyDescriptor = keyDescriptor,
        keyStringField = keyStringField,
        imageField = imageField,
        converter = converter,
    )
}

private fun resolveMemoryLookup(memoryCacheClass: ClassDef): Method {
    val matches = memoryCacheClass.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.size == 1 &&
            isMemoryKeyType(method.parameterTypes.single().toString()) &&
            isMemoryValueType(method.returnType)
    }
    return requireExactlyOne("Coil memory-cache lookup", matches)
}

/**
 * Resolves the strong cache's internal map from `memoryLookup`:
 * `strongField` -> wrapper field -> wrapper cast -> map field -> `Map` cast.
 */
private fun resolveCoilStrongMapFields(
    memoryLookup: Method,
    strongCacheField: FieldReference,
): CoilStrongMapFields? {
    val instructions = memoryLookup.implementation?.instructions?.toList() ?: return null
    for ((index, instruction) in instructions.withIndex()) {
        if (instruction.opcode != Opcode.IGET_OBJECT) continue
        if (instruction.getReference<FieldReference>()?.toString() != strongCacheField.toString()) continue
        val strongTarget = (instruction as? TwoRegisterInstruction)?.registerA ?: continue

        val wrapperRead = instructions.getOrNull(index + 1) ?: continue
        if (wrapperRead.opcode != Opcode.IGET_OBJECT) continue
        val wrapperObject = wrapperRead as? TwoRegisterInstruction ?: continue
        if (wrapperObject.registerB != strongTarget) continue
        val wrapperField = wrapperRead.getReference<FieldReference>() ?: continue
        val wrapperTarget = wrapperObject.registerA

        val wrapperCast = instructions.getOrNull(index + 2) ?: continue
        if (wrapperCast.opcode != Opcode.CHECK_CAST) continue
        if ((wrapperCast as? OneRegisterInstruction)?.registerA != wrapperTarget) continue
        val wrapperCastType = wrapperCast.getReference<TypeReference>()?.type ?: continue

        val mapRead = instructions.getOrNull(index + 3) ?: continue
        if (mapRead.opcode != Opcode.IGET_OBJECT) continue
        val mapObject = mapRead as? TwoRegisterInstruction ?: continue
        if (mapObject.registerB != wrapperTarget) continue
        val mapField = mapRead.getReference<FieldReference>() ?: continue
        val mapTarget = mapObject.registerA

        val mapCast = instructions.getOrNull(index + 4) ?: continue
        if (mapCast.opcode != Opcode.CHECK_CAST) continue
        if ((mapCast as? OneRegisterInstruction)?.registerA != mapTarget) continue
        val mapCastType = mapCast.getReference<TypeReference>()?.type ?: continue
        if (mapCastType != MAP_DESCRIPTOR && mapCastType != LINKED_MAP_DESCRIPTOR) continue

        return CoilStrongMapFields(
            wrapperField = wrapperField,
            wrapperDescriptor = wrapperCastType,
            mapField = mapField,
        )
    }
    return null
}

private fun hasCacheKeyAccessor(descriptor: String): Boolean {
    val classDef = classDefByOrNull(descriptor) ?: return false
    return classDef.methods.count { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.isEmpty() &&
            isSetAccessorReturnType(method.returnType)
    } == 1
}

private fun isSetAccessorReturnType(descriptor: String): Boolean {
    if (descriptor == SET_DESCRIPTOR || descriptor in SET_IMPLEMENTATION_DESCRIPTORS) return true
    val classDef = classDefByOrNull(descriptor) ?: return false
    if (classDef.interfaces.any { it.toString() == SET_DESCRIPTOR }) return true
    val superclass = classDef.superclass ?: return false
    return isSetAccessorReturnType(superclass)
}

private fun hasWeakCacheBackingShape(descriptor: String): Boolean {
    val classDef = classDefByOrNull(descriptor) ?: return false
    val instanceFields = classDef.fields.filterNot { AccessFlags.STATIC.isSet(it.accessFlags) }
    return instanceFields.count { it.type == OBJECT_DESCRIPTOR } == 1 &&
        instanceFields.any { it.type == INTEGER_DESCRIPTOR }
}

private fun isMemoryKeyType(descriptor: String): Boolean {
    val classDef = classDefByOrNull(descriptor) ?: return false
    val instanceFields = classDef.fields.filterNot { AccessFlags.STATIC.isSet(it.accessFlags) }
    return instanceFields.count { it.type == STRING_DESCRIPTOR } == 1 &&
        instanceFields.any { it.type == MAP_DESCRIPTOR }
}

private fun isMemoryValueType(descriptor: String): Boolean {
    val classDef = classDefByOrNull(descriptor) ?: return false
    val instanceFields = classDef.fields.filterNot { AccessFlags.STATIC.isSet(it.accessFlags) }
    return instanceFields.count { it.type == MAP_DESCRIPTOR } == 1 &&
        instanceFields.any { field -> isCoilImageType(field.type) }
}

private fun isCoilImageType(descriptor: String): Boolean {
    val classDef = classDefByOrNull(descriptor) ?: return false
    return classDef.methods.any { method ->
        method.name == "getWidth" &&
            method.parameterTypes.isEmpty() &&
            method.returnType == INTEGER_DESCRIPTOR
    } && classDef.methods.any { method ->
        method.name == "getHeight" &&
            method.parameterTypes.isEmpty() &&
            method.returnType == INTEGER_DESCRIPTOR
    }
}
