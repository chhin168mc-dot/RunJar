package com.name.obf;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.BufferedOutputStream;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.zip.Deflater;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.jar.*;
import java.util.regex.Pattern;

/**
 * Maven Mojo: phase "package"
 *   1) Obfuscate ឈ្មោះ class ទាំងអស់ទៅជាអក្សរ Unicode មើលមិនឃើញ
 *   2) លុប META-INF/maven/** និង Manifest attributes ដែលបង្ហាញថា build ដោយ Maven
 *   3) Encrypt String literal ណាដែលជា URL/API endpoint (XOR + Base64, key ចៃដន្យរាល់ build)
 *      រួចបញ្ចូល helper class មួយសម្រាប់ decrypt វិញនៅ runtime
 *   4) កាត់បន្ថយទំហំ JAR (strip debug info) និងបង្កើនល្បឿន build
 */
@Mojo(name = "obfuscate", defaultPhase = org.apache.maven.plugins.annotations.LifecyclePhase.PACKAGE)
public class ObfMojoFinal extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true)
    private MavenProject project;

    @Parameter(defaultValue = "${project.build.directory}/${project.build.finalName}.jar")
    private File sourceJar;

    @Parameter(defaultValue = "${project.build.directory}/${project.build.finalName}-obf.jar")
    private File targetJar;

    @Parameter(defaultValue = "true")
    private boolean deleteOriginal;

    /** លុប debug attributes (line numbers, local vars, source file) ដើម្បីបង្រួមទំហំ JAR និង build លឿន */
    @Parameter(defaultValue = "true")
    private boolean stripDebugInfo;

    /** បើ true, String constant ណាដែលត្រូវនឹង secretUrlPattern នឹងត្រូវបាន encrypt */
    @Parameter(defaultValue = "true")
    private boolean encryptSecrets;

    /** Regex កំណត់ string literal ណាខ្លះត្រូវ encrypt (default = URL http/https/ws/wss ណាមួយ) */
    @Parameter(defaultValue = "^(https?://|wss?://).*$")
    private String secretUrlPattern;

    private static final char[] INVISIBLE = { '\u3164', '\u200B', '\u200C', '\u200D' };

    private static final Set<String> STRIP_MANIFEST_KEYS = new HashSet<>(Arrays.asList(
            "Built-By", "Build-Jdk", "Build-Jdk-Spec", "Build-OS", "Created-By",
            "Archiver-Version", "Implementation-Vendor", "Implementation-Vendor-Id",
            "Specification-Vendor", "Maven-Version",
            "X-Compile-Source-JDK", "X-Compile-Target-JDK"
    ));

    @Override
    public void execute() throws MojoExecutionException {
        if (sourceJar == null || !sourceJar.exists()) {
            throw new MojoExecutionException("រកមិនឃើញ source JAR: " + sourceJar);
        }
        try {
            obfuscate(sourceJar, targetJar);
            getLog().info("Obfuscated JAR សរសេររួច: " + targetJar.getAbsolutePath());

            if (project.getArtifact() != null) {
                project.getArtifact().setFile(targetJar);
            }
            if (deleteOriginal && !sourceJar.getAbsolutePath().equals(targetJar.getAbsolutePath())) {
                if (!sourceJar.delete()) {
                    getLog().warn("លុប jar ដើមមិនបាន: " + sourceJar.getAbsolutePath());
                }
            }
        } catch (Exception e) {
            throw new MojoExecutionException("Obfuscation បរាជ័យ", e);
        }
    }

    private void obfuscate(File in, File out) throws Exception {
        try (JarFile jar = new JarFile(in)) {

            // --- ១. ប្រមូលបញ្ជី entries និងបង្កើតផែនទីឈ្មោះ class ថ្មី ---
            List<JarEntry> entriesToProcess = new ArrayList<>();
            Map<String, String> renameMap = new HashMap<>();
            Set<String> used = new HashSet<>();
            Random rnd = new Random(42);
            int counter = 0;

            Enumeration<JarEntry> e = jar.entries();
            while (e.hasMoreElements()) {
                JarEntry je = e.nextElement();
                String name = je.getName();
                if (je.isDirectory() || name.equals(JarFile.MANIFEST_NAME) || isMavenMetadata(name)) {
                    continue;
                }
                entriesToProcess.add(je);

                if (name.endsWith(".class")) {
                    String internal = name.substring(0, name.length() - 6);
                    String newName;
                    do {
                        newName = invisibleName(counter++, rnd);
                    } while (!used.add(newName));
                    renameMap.put(internal, newName);
                }
            }

            // ឈ្មោះ helper class សម្រាប់ decrypt — ជៀសវាងប៉ះទង្គិចជាមួយ renameMap ខាងលើ
            String helperInternal;
            do {
                helperInternal = invisibleName(counter++, rnd);
            } while (!used.add(helperInternal));

            // key ចៃដន្យថ្មីរាល់ build
            byte[] secretKey = new byte[16];
            new SecureRandom().nextBytes(secretKey);

            Remapper remapper = new Remapper() {
                @Override
                public String map(String name) {
                    return renameMap.getOrDefault(name, name);
                }
            };

            Pattern urlPattern = encryptSecrets ? Pattern.compile(secretUrlPattern) : null;
            int readerFlags = stripDebugInfo ? ClassReader.SKIP_DEBUG : 0;

            // --- ២. Manifest សម្អាត ---
            Manifest mf = jar.getManifest();
            if (mf == null) {
                mf = new Manifest();
            }
            mf.getMainAttributes().putValue("Manifest-Version", "1.0");
            String mainClass = mf.getMainAttributes().getValue("Main-Class");
            if (mainClass != null) {
                String internal = mainClass.replace('.', '/');
                String newMain = renameMap.get(internal);
                if (newMain != null) {
                    mf.getMainAttributes().putValue("Main-Class", newMain.replace('/', '.'));
                }
            }
            for (String key : STRIP_MANIFEST_KEYS) {
                mf.getMainAttributes().remove(new Attributes.Name(key));
            }
            mf.getEntries().clear();

            // --- ៣. សរសេរ jar ម្តងគត់ (ប្រើ BufferedOutputStream ដើម្បីល្បឿនលឿន) ---
            try (JarOutputStream jos = new JarOutputStream(new BufferedOutputStream(new FileOutputStream(out), 131072), mf)) {
                jos.setLevel(Deflater.BEST_SPEED);
                int[] encryptedCount = {0};

                for (JarEntry je : entriesToProcess) {
                    String name = je.getName();
                    if (name.endsWith(".class")) {
                        byte[] bytes;
                        try (InputStream input = new BufferedInputStream(jar.getInputStream(je), 65536)) {
                            bytes = input.readAllBytes();
                        }
                        String internal = name.substring(0, name.length() - 6);

                        ClassReader cr = new ClassReader(bytes);
                        ClassWriter cw = new ClassWriter(0);

                        ClassVisitor chain = cw;
                        if (encryptSecrets) {
                            chain = new SecretEncryptingVisitor(chain, helperInternal, secretKey, urlPattern, encryptedCount);
                        }
                        ClassVisitor withRemap = new ClassRemapper(chain, remapper);

                        cr.accept(withRemap, readerFlags);

                        String newName = renameMap.getOrDefault(internal, internal);
                        jos.putNextEntry(new JarEntry(newName + ".class"));
                        jos.write(cw.toByteArray());
                        jos.closeEntry();
                    } else {
                        jos.putNextEntry(new JarEntry(name));
                        try (InputStream input = new BufferedInputStream(jar.getInputStream(je), 65536)) {
                            byte[] buffer = new byte[65536];
                            int count;
                            while ((count = input.read(buffer)) != -1) {
                                jos.write(buffer, 0, count);
                            }
                        }
                        jos.closeEntry();
                    }
                }

                if (encryptSecrets) {
                    getLog().info("String literal ត្រូវបាន encrypt: " + encryptedCount[0]);
                    byte[] helperClassBytes = generateHelperClass(helperInternal, secretKey);
                    jos.putNextEntry(new JarEntry(helperInternal + ".class"));
                    jos.write(helperClassBytes);
                    jos.closeEntry();
                }
            }
        }
    }

    /** ClassVisitor ដែលជំនួស LDC "http://..." ដោយ encrypted string + ហៅ helper.d(...) វិញ */
    private static class SecretEncryptingVisitor extends ClassVisitor {
        private final String helperInternal;
        private final byte[] key;
        private final Pattern pattern;
        private final int[] counter;

        SecretEncryptingVisitor(ClassVisitor cv, String helperInternal, byte[] key, Pattern pattern, int[] counter) {
            super(Opcodes.ASM9, cv);
            this.helperInternal = helperInternal;
            this.key = key;
            this.pattern = pattern;
            this.counter = counter;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (mv == null) {
                return null;
            }
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof String && pattern.matcher((String) value).matches()) {
                        String encrypted = xorBase64Encode((String) value, key);
                        counter[0]++;
                        super.visitLdcInsn(encrypted);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, helperInternal, "d",
                                "(Ljava/lang/String;)Ljava/lang/String;", false);
                    } else {
                        super.visitLdcInsn(value);
                    }
                }
            };
        }
    }

    private static String xorBase64Encode(String plain, byte[] key) {
        byte[] data = plain.getBytes(StandardCharsets.UTF_8);
        byte[] enc = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            enc[i] = (byte) (data[i] ^ key[i % key.length]);
        }
        return Base64.getEncoder().encodeToString(enc);
    }

    private static byte[] generateHelperClass(String internalName, byte[] key) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, internalName, null, "java/lang/Object", null);

        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "K", "[B", null, null).visitEnd();

        MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitIntInsn(Opcodes.BIPUSH, key.length);
        clinit.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
        for (int i = 0; i < key.length; i++) {
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitIntInsn(Opcodes.BIPUSH, i);
            clinit.visitIntInsn(Opcodes.BIPUSH, key[i]);
            clinit.visitInsn(Opcodes.BASTORE);
        }
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, internalName, "K", "[B");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "d",
                "(Ljava/lang/String;)Ljava/lang/String;", null, null);
        mv.visitCode();

        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getDecoder", "()Ljava/util/Base64$Decoder;", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Decoder", "decode", "(Ljava/lang/String;)[B", false);
        mv.visitVarInsn(Opcodes.ASTORE, 1);

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARRAYLENGTH);
        mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
        mv.visitVarInsn(Opcodes.ASTORE, 2);

        mv.visitFieldInsn(Opcodes.GETSTATIC, internalName, "K", "[B");
        mv.visitInsn(Opcodes.ARRAYLENGTH);
        mv.visitVarInsn(Opcodes.ISTORE, 3);

        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, 4);

        Label loopStart = new Label();
        Label loopEnd = new Label();
        mv.visitLabel(loopStart);
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARRAYLENGTH);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, loopEnd);

        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitInsn(Opcodes.BALOAD);
        mv.visitFieldInsn(Opcodes.GETSTATIC, internalName, "K", "[B");
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitInsn(Opcodes.IREM);
        mv.visitInsn(Opcodes.BALOAD);
        mv.visitInsn(Opcodes.IXOR);
        mv.visitInsn(Opcodes.I2B);
        mv.visitInsn(Opcodes.BASTORE);

        mv.visitIincInsn(4, 1);
        mv.visitJumpInsn(Opcodes.GOTO, loopStart);

        mv.visitLabel(loopEnd);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/String");
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitFieldInsn(Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets", "UTF_8", "Ljava/nio/charset/Charset;");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>", "([BLjava/nio/charset/Charset;)V", false);
        mv.visitInsn(Opcodes.ARETURN);

        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private boolean isMavenMetadata(String entryName) {
        return entryName.startsWith("META-INF/maven/")
                || entryName.equals("META-INF/pom.xml")
                || entryName.equals("META-INF/pom.properties")
                || entryName.startsWith("META-INF/maven-metadata")
                || entryName.startsWith("META-INF/plexus/");
    }

    private String invisibleName(int index, Random rnd) {
        int len = 2 + rnd.nextInt(4);
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(INVISIBLE[rnd.nextInt(INVISIBLE.length)]);
        }
        return sb.toString();
    }
}
