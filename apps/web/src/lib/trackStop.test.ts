import { beforeEach, describe, expect, it, vi } from 'vitest';
import { memoryStorage } from '../test/memoryStorage';
import { clearStoppedByUser, markStoppedByUser, wasStoppedByUser } from './trackStop';

beforeEach(() => vi.stubGlobal('localStorage', memoryStorage()));

describe('trackStop', () => {
  it('remembers a stop per trip and forgets it when started again', () => {
    expect(wasStoppedByUser('a')).toBe(false);
    markStoppedByUser('a');
    markStoppedByUser('b');
    expect(wasStoppedByUser('a')).toBe(true);
    expect(wasStoppedByUser('b')).toBe(true);
    clearStoppedByUser('a');
    expect(wasStoppedByUser('a')).toBe(false);
    expect(wasStoppedByUser('b')).toBe(true);
  });

  it('survives a corrupt value', () => {
    localStorage.setItem('mms.trackprompt.stopped', '{nope');
    expect(wasStoppedByUser('a')).toBe(false);
  });
});
