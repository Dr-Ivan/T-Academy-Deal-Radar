package academy.dealradar.provider;

import academy.dealradar.domain.Offer;
import java.io.IOException;
import java.util.List;

@FunctionalInterface
interface OfferAdapter {

    List<Offer> parse(byte[] body, String productId, String providerId) throws IOException;
}
