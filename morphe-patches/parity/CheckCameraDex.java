import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.analysis.ClassPath;
import com.android.tools.smali.dexlib2.analysis.DexClassProvider;
import com.android.tools.smali.dexlib2.analysis.MethodAnalyzer;
import com.android.tools.smali.dexlib2.analysis.RegisterType;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;

class CheckCameraDex {
    public static void main(String[] args) throws Exception {
        var classes = new HashSet<>(Arrays.asList(args).subList(1, args.length));
        var dexFiles = new ArrayList<DexFile>();
        var container = DexFileFactory.loadDexContainer(new File(args[0]), Opcodes.getDefault());
        for (var entry : container.getDexEntryNames()) {
            dexFiles.add(container.getEntry(entry).getDexFile());
        }
        var providers = dexFiles.stream().map(DexClassProvider::new).toList();
        var classPath = new ClassPath(providers, false, ClassPath.NOT_SPECIFIED);
        int methods = 0;
        int errors = 0;
        for (var dexFile : dexFiles) {
            for (var dexClass : dexFile.getClasses()) {
                if (!classes.remove(dexClass.getType())) continue;
                for (var method : dexClass.getMethods()) {
                    if (method.getImplementation() == null) continue;
                    methods++;
                    var analyzer = new MethodAnalyzer(classPath, method, null, false);
                    if (analyzer.getAnalysisException() != null) {
                        System.err.println(analyzer.getAnalysisException());
                        errors++;
                        continue;
                    }
                    for (var instruction : analyzer.getAnalyzedInstructions()) {
                        var dexInstruction = instruction.getInstruction();
                        var opcode = dexInstruction.getOpcode().name;
                        if (!opcode.startsWith("iget") && !opcode.startsWith("iput")) continue;
                        var registers = (TwoRegisterInstruction) dexInstruction;
                        var receiver = instruction.getPreInstructionRegisterType(registers.getRegisterB());
                        if (receiver.category == RegisterType.CONFLICTED) {
                            System.err.printf("%s.%s offset 0x%x: conflicting instance-field receiver%n",
                                    method.getDefiningClass(), method.getName(),
                                    analyzer.getInstructionAddress(instruction));
                            errors++;
                        }
                    }
                }
            }
        }
        if (!classes.isEmpty()) throw new IllegalArgumentException("Missing audited classes " + classes);
        System.out.printf("Analyzed %d camera methods and found %d DEX register errors%n", methods, errors);
        if (errors != 0) System.exit(1);
    }
}
