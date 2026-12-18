package app.crimera.patches.newx;

import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Run against a locally patched NewX APK to verify the generated DEX instructions.
 * java -cp morphe-desktop-all.jar VerifyDefaultVideoSpeed.java patched.apk
 */
public final class VerifyDefaultVideoSpeed {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void checkJump(List<Instruction> code, int from, int to, Opcode opcode) {
        Instruction branch = code.get(from);
        check(branch.getOpcode() == opcode, "Unexpected branch opcode");
        int distance = code.subList(from, to).stream().mapToInt(Instruction::getCodeUnits).sum();
        check(((OffsetInstruction) branch).getCodeOffset() == distance, "Unexpected branch target");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Usage: VerifyDefaultVideoSpeed <patched.apk>");
        var dex = DexFileFactory.loadDexContainer(new File(args[0]), Opcodes.getDefault());
        int persistent = 0, inline = 0, viewer = 0;
        for (String entry : dex.getDexEntryNames()) {
            for (var owner : dex.getEntry(entry).getDexFile().getClasses()) {
                String type = owner.getType();
                if (!type.startsWith("Lcom/x/media/")) continue;
                for (var method : owner.getMethods()) {
                    if (method.getImplementation() == null) continue;
                    List<Instruction> code = new ArrayList<>();
                    method.getImplementation().getInstructions().forEach(code::add);
                    for (int i = 0; i < code.size(); i++) {
                        if (!(code.get(i) instanceof ReferenceInstruction ref)
                                || !(ref.getReference() instanceof StringReference key)) continue;
                        if ("newx.post_actions_media.default_video_speed".equals(key.getString())) {
                            if (!type.startsWith("Lcom/x/media/playback/")) {
                                checkJump(code, i + 5, i + 7, Opcode.IF_EQZ);
                                check(code.get(i - 1).getOpcode() == Opcode.SGET_OBJECT, "Missing default viewer speed");
                                int dest = ((OneRegisterInstruction) code.get(i - 1)).getRegisterA();
                                check(((OneRegisterInstruction) code.get(i + 6)).getRegisterA() == dest,
                                        "Viewer speed register mismatch");
                                viewer++;
                                continue;
                            }
                            boolean isInline = type.startsWith("Lcom/x/media/playback/ui/");
                            int ctor = i + (isInline ? 9 : 7);
                            checkJump(code, i + 5, ctor, Opcode.IF_EQZ);
                            check(code.get(ctor).getOpcode() == Opcode.INVOKE_DIRECT_RANGE, "Missing original constructor");
                            var call = (RegisterRangeInstruction) code.get(ctor);
                            int rate = ((OneRegisterInstruction) code.get(i + (isInline ? 7 : 6))).getRegisterA();
                            check(rate == call.getStartRegister() + 5, "Incorrect speed argument");
                            if (isInline) {
                                int mask = call.getStartRegister() + call.getRegisterCount() - 1;
                                var replacement = (NarrowLiteralInstruction) code.get(i + 8);
                                check(((OneRegisterInstruction) replacement).getRegisterA() == mask, "Incorrect default mask register");
                                int original = -1;
                                for (int k = i - 1; k >= 0; k--) {
                                    if (code.get(k) instanceof OneRegisterInstruction r && r.getRegisterA() == mask
                                            && code.get(k) instanceof NarrowLiteralInstruction n) {
                                        original = n.getNarrowLiteral();
                                        break;
                                    }
                                }
                                check(original != -1 && (original ^ replacement.getNarrowLiteral()) == 8
                                        && (original & 8) != 0, "Only the speed default bit may change");
                                inline++;
                            } else {
                                persistent++;
                            }
                        }
                    }
                }
            }
        }
        System.out.printf("persistent=%d inline=%d viewer=%d%n", persistent, inline, viewer);
        check(persistent == 1 && inline == 2 && viewer == 1, "Unexpected patch site count");
    }
}
