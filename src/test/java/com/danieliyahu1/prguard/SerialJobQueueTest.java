package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.queue.SerialJobQueue;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import org.junit.jupiter.api.Test;

class SerialJobQueueTest {

	private static PullRequestJob job(String key, String sha) {
		String[] parts = key.split("#");
		return PullRequestJob.of(key, parts[0], Integer.parseInt(parts[1]), "synchronize", sha,
				"master", "https://github.com/" + parts[0] + ".git", null);
	}

	@Test
	void jobsRunInOrderOneAtATime() throws Exception {
		SerialJobQueue queue = new SerialJobQueue();
		PullRequestJob first = job("o/r#1", "a");
		PullRequestJob second = job("o/r#2", "b");
		queue.enqueue(first);
		queue.enqueue(second);
		assertThat(queue.take(10)).isEqualTo(first);
		assertThat(queue.depth()).isEqualTo(1);
		queue.complete(first);
		assertThat(queue.take(10)).isEqualTo(second);
		queue.complete(second);
		assertThat(queue.take(10)).isNull();
	}

	@Test
	void newerPushReplacesPendingJobForSamePr() throws Exception {
		SerialJobQueue queue = new SerialJobQueue();
		PullRequestJob old = job("o/r#1", "old");
		PullRequestJob updated = job("o/r#1", "new");
		PullRequestJob other = job("o/r#2", "other");
		assertThat(queue.enqueue(old)).isFalse();
		assertThat(queue.enqueue(other)).isFalse();
		assertThat(queue.enqueue(updated)).isTrue();
		assertThat(queue.take(10)).isEqualTo(updated);
		queue.complete(updated);
		assertThat(queue.take(10)).isEqualTo(other);
		queue.complete(other);
		assertThat(queue.depth()).isZero();
	}

	@Test
	void newerPushCancelsRunningJobForSamePr() throws Exception {
		SerialJobQueue queue = new SerialJobQueue();
		PullRequestJob running = job("o/r#1", "old");
		queue.enqueue(running);
		assertThat(queue.take(10)).isEqualTo(running);
		assertThat(queue.enqueue(job("o/r#1", "new"))).isTrue();
		assertThat(queue.isCancelled(running)).isTrue();
		queue.complete(running);
		assertThat(queue.isCancelled(running)).isFalse();
	}

	@Test
	void closeWakesWaitingTaker() throws Exception {
		SerialJobQueue queue = new SerialJobQueue();
		queue.close();
		assertThat(queue.take(10)).isNull();
	}
}
