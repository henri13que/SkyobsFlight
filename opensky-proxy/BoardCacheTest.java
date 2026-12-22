import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

class BoardCacheTest {
    public static void main(String[] args) throws Exception {
        var query = Map.of("iata","TGD");
        var calls = new AtomicInteger();
        var board = new BoardCache(2, code -> {
            calls.incrementAndGet();
            return new OpenSkyProxy.Upstream(200,"{\"departures\":[],\"arrivals\":[]}",null);
        });
        assert board.get(Map.of("iata","BAD"),1).status()==400;
        assert board.get(query,1).status()==200;
        assert board.get(query,299).status()==200 && calls.get()==1;
        assert board.get(query,301).status()==200 && calls.get()==2;
        assert board.get(query,601).status()==429;
        for (int status : new int[]{401,403,429,503}) {
            var error = new BoardCache(1, code -> new OpenSkyProxy.Upstream(status,"",null));
            assert error.get(query,1).status()==(status==503 ? 502 : status);
        }
        System.out.println("BoardCache OK");
    }
}
