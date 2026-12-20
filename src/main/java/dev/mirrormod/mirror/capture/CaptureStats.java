package dev.mirrormod.mirror.capture;

/**
 * Capture time per published frame, for the self-test report and the Windows CI job. Times are wall-clock
 * milliseconds on the capture thread: "grab" is the source call ({@code PrintWindow} and friends), "convert" the
 * crop + swizzle + downscale pass. The session's first frame (which also allocates bitmaps and buffers) is reported on
 * its own and left out of the averages and the worst case. The frame intervals (time between two published frames,
 * over the last few hundred frames, not across pauses) show how even the pacing is: about 33 ms each at 30 fps.
 *
 * @param frames               frames published so far
 * @param failures             grabs that failed or threw
 * @param firstFrameMillis     total time of the first frame, NaN before it
 * @param averageMillis        mean total time of the frames after the first, NaN if there are none
 * @param worstMillis          longest total time of the frames after the first, NaN if there are none
 * @param averageGrabMillis    mean grab part, NaN if there are none
 * @param averageConvertMillis mean convert part, NaN if there are none
 * @param intervalP50Millis    median time between two published frames, NaN before the second frame
 * @param intervalP95Millis    95th percentile of that time, NaN before the second frame
 */
public record CaptureStats(
		long frames,
		long failures,
		double firstFrameMillis,
		double averageMillis,
		double worstMillis,
		double averageGrabMillis,
		double averageConvertMillis,
		double intervalP50Millis,
		double intervalP95Millis) {

	/** The frame rate the average capture time would allow, NaN if unknown. */
	public double capacityFps() {
		return averageMillis > 0 ? 1000.0 / averageMillis : Double.NaN;
	}
}
