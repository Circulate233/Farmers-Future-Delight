package xy177.farmersfuturedelight.core;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.util.Collections;
import java.util.Map;
import java.util.function.UnaryOperator;

public final class TransformedSections {
    private TransformedSections() {}

    public static void run(Class<?> test) throws Exception {
        run(test, Collections.emptyMap());
    }

    public static void run(Class<?> test, Map<String, UnaryOperator<byte[]>> transforms) throws Exception {
        URLClassLoader original = (URLClassLoader) test.getClassLoader();
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader isolated = new URLClassLoader(original.getURLs(), original.getParent()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                UnaryOperator<byte[]> transform = transforms.get(name);
                if (transform == null && (Boolean.getBoolean("ffd.test.baseline")
                        || !name.equals("net.minecraft.world.chunk.BlockStateContainer"))) return super.findClass(name);
                try (InputStream stream = getResourceAsStream(name.replace('.', '/') + ".class")) {
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    for (int n; (n = stream.read(buffer)) != -1;) output.write(buffer, 0, n);
                    if (transform != null) {
                        byte[] bytes = transform.apply(output.toByteArray());
                        return defineClass(name, bytes, 0, bytes.length);
                    }
                    byte[] bytes = FFDSectionChangeTransformer.transform(output.toByteArray());
                    if (FFDSectionChangeTransformer.transform(bytes) != bytes) throw new AssertionError("double patch");
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (java.io.IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        }) {
            Thread.currentThread().setContextClassLoader(isolated);
            Class.forName(test.getName(), true, isolated).getMethod("execute").invoke(null);
        } catch (InvocationTargetException e) {
            throw new AssertionError(e.getCause());
        } finally {
            Thread.currentThread().setContextClassLoader(context);
        }
    }
}
