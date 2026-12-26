package academy.dealradar.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class FilePaths {

    private FilePaths() {}

    public static boolean sameFile(Path first, Path second) throws IOException {
        var path = first.toAbsolutePath().normalize();
        var other = second.toAbsolutePath().normalize();
        return path.equals(other) || (Files.exists(path) && Files.exists(other) && Files.isSameFile(path, other));
    }
}
