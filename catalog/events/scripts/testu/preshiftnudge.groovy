import org.entermediadb.asset.MediaArchive

// Thin: the rule lives in tech.genailabs.tutor.PreshiftNudge.
MediaArchive archive = context.getPageValue("mediaarchive")
int sent = archive.getModuleManager().getBean("TestULearningModule").preshiftNudge(archive)
if (sent > 0) log.info("testu preshiftnudge: " + sent + " sent")
