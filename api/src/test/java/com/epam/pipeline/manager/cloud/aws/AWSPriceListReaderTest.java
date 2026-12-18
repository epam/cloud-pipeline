package com.epam.pipeline.manager.cloud.aws;

import com.epam.pipeline.entity.cluster.InstanceOffer;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.test.creator.region.RegionCreatorUtils;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;

@SuppressWarnings("checkstyle:magicnumber")
public class AWSPriceListReaderTest {

    private static final double COMPARISON_ERROR = 0.1;
    private final AwsRegion region = RegionCreatorUtils.getDefaultAwsRegion();

    @Test
    public void readShouldLoadAndParsePriceList() throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("prices/aws.price.list.csv");
             InputStreamReader isr = new InputStreamReader(Objects.requireNonNull(is));
             BufferedReader br = new BufferedReader(isr);
             AWSPriceListReader plr = new AWSPriceListReader(br, region, Collections.emptySet())) {
            final List<InstanceOffer> offers = plr.read();
            assertThat(offers.size(), is(2));
            assertInstance(offers.get(0), getCPUInstanceOffer(region));
            assertInstance(offers.get(1), getGPUInstanceOffer(region));
        }
    }

    @Test
    public void readShouldSkipNonSingleAzEbsOffersWhenEbsAzConfigurationIsPresent() throws IOException {
        final String csv = String.join("\n",
                "\"FormatVersion\",\"v1.0\"",
                "\"Disclaimer\",\"test\"",
                "\"Publication Date\",\"2026-01-01T00:00:00Z\"",
                "\"Version\",\"20260101000000\"",
                "\"OfferCode\",\"AmazonEC2\"",
                "\"SKU\",\"TermType\",\"Unit\",\"PricePerUnit\",\"Currency\",\"Instance Type\","
                        + "\"Tenancy\",\"Operating System\",\"Product Family\",\"Volume Type\","
                        + "\"Volume API Name\",\"vCPU\",\"GPU\",\"Instance Family\",\"Memory\",\"EBS AZ Configuration\"",
                "\"5G4TA8Z4MUKE6MJB\",\"OnDemand\",\"Hrs\",\"0.192\",\"USD\",\"m5.xlarge\","
                        + "\"Shared\",\"Linux\",\"Compute Instance\",\"\",\"\",\"4\",\"0\",\"General purpose\",\"16 GiB\",\"\"",
                "\"43AUDFP7M3XV6YHQ\",\"OnDemand\",\"GB-Mo\",\"0.0952\",\"USD\",\"\","
                        + "\"\",\"\",\"Storage\",\"General Purpose\",\"gp3\",\"0\",\"0\",\"\",\"\",\"single-az\"",
                "\"R2C26UGYSEWEE6ZW\",\"OnDemand\",\"GB-Mo\",\"0.1904\",\"USD\",\"\","
                        + "\"\",\"\",\"Storage\",\"General Purpose\",\"gp3\",\"0\",\"0\",\"\",\"\",\"multi-az-1\""
        );
        try (BufferedReader br = new BufferedReader(new StringReader(csv));
             AWSPriceListReader plr = new AWSPriceListReader(br, region, Collections.emptySet())) {
            final List<InstanceOffer> offers = plr.read();
            assertThat(offers.size(), is(2));
            assertThat(offers.get(0).getSku(), is("5G4TA8Z4MUKE6MJB"));
            assertThat(offers.get(1).getSku(), is("43AUDFP7M3XV6YHQ"));
        }
    }

    private static InstanceOffer getCPUInstanceOffer(final AwsRegion region) {
        final InstanceOffer offer = new InstanceOffer();
        offer.setSku("5G4TA8Z4MUKE6MJB");
        offer.setTermType("OnDemand");
        offer.setUnit("Hrs");
        offer.setPricePerUnit(0.192);
        offer.setCurrency("USD");
        offer.setInstanceType("m5.xlarge");
        offer.setTenancy("Shared");
        offer.setOperatingSystem("Linux");
        offer.setProductFamily("Compute Instance");
        offer.setVCPU(4);
        offer.setMemory(16.0);
        offer.setMemoryUnit("GiB");
        offer.setInstanceFamily("General purpose");
        offer.setGpu(0);
        offer.setGpuDevice(null);
        offer.setRegionId(region.getId());
        offer.setCloudProvider(region.getProvider());
        return offer;
    }

    private static InstanceOffer getGPUInstanceOffer(final AwsRegion region) {
        final InstanceOffer offer = new InstanceOffer();
        offer.setSku("3P84N5G49RGRCA2G");
        offer.setTermType("OnDemand");
        offer.setUnit("Hrs");
        offer.setPricePerUnit(6.2392);
        offer.setCurrency("USD");
        offer.setInstanceType("g5.12xlarge");
        offer.setTenancy("Dedicated");
        offer.setOperatingSystem("Linux");
        offer.setProductFamily("Compute Instance");
        offer.setVCPU(48);
        offer.setMemory(192.0);
        offer.setMemoryUnit("GiB");
        offer.setInstanceFamily("GPU instance");
        offer.setGpu(4);
        offer.setGpuDevice(null);
        offer.setRegionId(region.getId());
        offer.setCloudProvider(region.getProvider());
        return offer;
    }

    private static void assertInstance(final InstanceOffer actual, final InstanceOffer expected) {
        assertThat(actual.getSku(), is(expected.getSku()));
        assertThat(actual.getTermType(), is(expected.getTermType()));
        assertThat(actual.getUnit(), is(expected.getUnit()));
        assertThat(actual.getPricePerUnit(), is(closeTo(expected.getPricePerUnit(), COMPARISON_ERROR)));
        assertThat(actual.getCurrency(), is(expected.getCurrency()));
        assertThat(actual.getInstanceType(), is(expected.getInstanceType()));
        assertThat(actual.getTenancy(), is(expected.getTenancy()));
        assertThat(actual.getOperatingSystem(), is(expected.getOperatingSystem()));
        assertThat(actual.getProductFamily(), is(expected.getProductFamily()));
        assertThat(actual.getVCPU(), is(expected.getVCPU()));
        assertThat(actual.getMemory(), is(closeTo(expected.getMemory(), COMPARISON_ERROR)));
        assertThat(actual.getMemoryUnit(), is(expected.getMemoryUnit()));
        assertThat(actual.getInstanceFamily(), is(expected.getInstanceFamily()));
        assertThat(actual.getGpu(), is(expected.getGpu()));
        assertThat(actual.getGpuDevice(), is(expected.getGpuDevice()));
        assertThat(actual.getRegionId(), is(expected.getRegionId()));
        assertThat(actual.getCloudProvider(), is(expected.getCloudProvider()));
    }
}
