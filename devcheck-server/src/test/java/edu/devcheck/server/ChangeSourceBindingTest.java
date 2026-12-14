package edu.devcheck.server;

import edu.devcheck.server.dto.ApiDtos.*;
import edu.devcheck.server.spi.ChangeAnalysis;
import edu.devcheck.server.support.DevCheckApiException;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ChangeSourceBindingTest {
    private static ChangeJobDto request(String type,String path,String side) {
        var fact=new ChangeFactDto("c","After.java",type,List.of("STAGED"),
                type.equals("RENAMED")?"Before.java":null,List.of("src"));
        var source=new SourceChunkDto("src",path,1,"class Test {}",side);
        return new ChangeJobDto("a".repeat(40),"tree","job",List.of(fact),List.of(),List.of(source));
    }

    @Test void rejectsExistingIdFromWrongFileOrSide() {
        for (var bad:List.of(request("MODIFIED","Other.java","WORKTREE"),
                request("DELETED","After.java","WORKTREE"),request("ADDED","After.java","BASELINE"),
                request("RENAMED","After.java","BASELINE"),request("RENAMED","Before.java","WORKTREE")))
            assertThrows(DevCheckApiException.class,()->ChangeAnalysis.validate(bad));
    }

    @Test void preservesBothRenameSidesAndOlderUnlabelledChunks() {
        for (var good:List.of(request("RENAMED","Before.java","BASELINE"),
                request("RENAMED","After.java","WORKTREE"),request("MODIFIED","After.java",null)))
            assertDoesNotThrow(()->ChangeAnalysis.validate(good));
    }
}
