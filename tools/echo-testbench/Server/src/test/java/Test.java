import com.neu.entities.PacketAttribute;
import com.neu.entities.HonHdr;

public class Test {

        public static void main(String[] args) {
             HonHdr splbHdr = new HonHdr(PacketAttribute.packetType.DATAPKG, (byte) 0,1,0,0,0);
        }

    }
